package com.campus.qa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.config.RagProperties;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.rag.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Executor;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeService {
    private final KbKnowledgeBaseMapper kbMapper;
    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;
    private final KbCategoryMapper categoryMapper;
    private final DocumentParser parser;
    private final TextSplitter splitter;
    private final EmbeddingService embedding;
    private final Retriever retriever;
    private final RagProperties props;
    private final PlatformTransactionManager transactions;
    private final DocumentOperationLocks operationLocks;
    private final DemoKnowledgeCatalog demoCatalog;
    private final KnowledgeDocumentRegistrar registrar;
    @Autowired @Qualifier("docProcessExecutor") private Executor executor;
    @Value("${app.upload-dir:./data/uploads}") private String uploadDir;
    /** 表格原样版 PDF 原件目录，按 <站点>/<资料文件名>.pdf 存放；缺省不存在时查看端自动回退文本。 */
    @Value("${app.pdf-origin-dir:./data/pdf-origin}") private String pdfOriginDir;

    /**
     * 解析资料对应的 PDF 原件路径：pdf-origin/<来源单位>/<文件名去扩展名>.pdf。
     * 找不到返回 null，调用方回退到文本渲染。
     */
    public Path pdfPath(KbDocument doc) {
        if (doc == null) return null;
        return pdfPath(doc.getSourceSite(), doc.getFileName());
    }

    /** 同上，但允许只给站点与文件名（学生端公开接口不加载完整实体）。 */
    public Path pdfPath(String site, String fileName) {
        String base = fileName == null ? "" : fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replace("/", "_").replace("\\", "_").trim();
        if (base.isEmpty()) return null;
        String siteDir = site == null ? "" : site.replace("/", "_").replace("\\", "_").trim();
        List<Path> candidates = new ArrayList<>();
        if (!siteDir.isEmpty()) candidates.add(Paths.get(pdfOriginDir, siteDir, base + ".pdf"));
        candidates.add(Paths.get(pdfOriginDir, base + ".pdf"));
        for (Path p : candidates) {
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    public KbKnowledgeBase getById(Long id) { return kbMapper.selectById(id); }
    public Long getDefaultKbId() {
        var kb = kbMapper.selectList(new LambdaQueryWrapper<KbKnowledgeBase>().orderByAsc(KbKnowledgeBase::getId).last("LIMIT 1"));
        if (kb.isEmpty()) throw new ApiException(503, "知识库尚未初始化");
        return kb.get(0).getId();
    }
    public Map<String,Object> coverage() {
        var all = listDocuments();
        var searchableReady = all.stream().filter(d ->
            !DataLevel.CORE.code().equals(DataLevel.of(d.getVisibility()))
                && KbDocument.READY.equals(d.getStatus())
                && embedding.signature().equals(d.getEmbeddingSignature())).toList();
        var coreReady = all.stream().filter(d ->
            DataLevel.CORE.code().equals(DataLevel.of(d.getVisibility()))
                && KbDocument.READY.equals(d.getStatus())).toList();
        var effectiveReady = new ArrayList<KbDocument>(searchableReady.size() + coreReady.size());
        effectiveReady.addAll(searchableReady);
        effectiveReady.addAll(coreReady);
        var names = searchableReady.stream().map(KbDocument::getFileName).collect(java.util.stream.Collectors.toSet());
        var suggestions = demoCatalog.questionsFor(names).stream().distinct().limit(16).toList();
        return Map.of("readyDocuments", searchableReady.size(), "unavailableDocuments", all.size() - effectiveReady.size(),
            "demoMaterials", searchableReady.stream().anyMatch(d -> d.getFileName().startsWith("【毕设演示】")),
            "documents", searchableReady.stream().map(d -> Map.of("id",d.getId(),"fileName",d.getFileName())).toList(),
            "levels", levelCounts(effectiveReady),
            "suggestions", suggestions);
    }

    /** 按数据分级统计已就绪资料：问答侧能看到的是 public + office，core 只走工单。 */
    private Map<String,Long> levelCounts(List<KbDocument> docs) {
        Map<String,Long> counts = new LinkedHashMap<>();
        for (DataLevel level : DataLevel.values()) counts.put(level.code(), 0L);
        for (KbDocument doc : docs) counts.merge(DataLevel.of(doc.getVisibility()), 1L, Long::sum);
        return counts;
    }
    public List<KbDocument> listDocuments() {
        return documentMapper.selectList(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getKbId, getDefaultKbId())
            .orderByDesc(KbDocument::getUploadTime).orderByDesc(KbDocument::getId));
    }
    public List<KbChunk> listChunks(Long id) {
        document(id);
        var chunks = chunkMapper.selectList(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, id).orderByAsc(KbChunk::getChunkIndex));
        chunks.forEach(c -> { c.setEmbedding(null); c.setVector(null); });
        return chunks;
    }
    /**
     * 资料正文预览：优先读原文件（保留标题层级与段落），原文件缺失时回退到切片拼接。
     * 供资料管理页的"查看"使用，管理员可据此核对原文与分级是否匹配。
     */
    public Map<String,Object> documentText(Long id) {
        var doc = document(id);
        String text = null;
        if (doc.getFilePath() != null) {
            try {
                text = parser.parsePages(doc.getFilePath()).stream()
                    .map(DocumentParser.PageText::text).collect(java.util.stream.Collectors.joining("\n"));
            } catch (Exception e) {
                log.warn("读取资料原文失败 id={}: {}", id, e.getMessage());
            }
        }
        if (text == null || text.isBlank()) {
            text = chunkMapper.selectList(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, id)
                    .orderByAsc(KbChunk::getChunkIndex)).stream()
                .map(KbChunk::getContent).collect(java.util.stream.Collectors.joining("\n\n"));
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("id", doc.getId());
        result.put("fileName", doc.getFileName());
        result.put("fileType", doc.getFileType());
        result.put("status", doc.getStatus());
        result.put("visibility", DataLevel.of(doc.getVisibility()));
        result.put("visibilityLabel", DataLevel.labelOf(doc.getVisibility()));
        result.put("category", DataCategory.of(doc.getCategory()));
        result.put("categoryLabel", DataCategory.labelOf(doc.getCategory()));
        result.put("sourceSite", doc.getSourceSite());
        result.put("sourceType", doc.getSourceType());
        result.put("chunkCount", doc.getChunkCount());
        result.put("charCount", doc.getCharCount());
        result.put("uploadTime", doc.getUploadTime());
        result.put("hasPdf", pdfPath(doc) != null);
        result.put("text", text);
        return result;
    }

    /** 资料对应的 PDF 原件；不存在时抛 404，由查看端回退文本。 */
    public Path documentPdf(Long id) {
        Path p = pdfPath(document(id));
        if (p == null) throw new ApiException(404, "该资料没有 PDF 原件");
        return p;
    }
    public KbDocument upload(MultipartFile file) throws Exception {
        return upload(file, DataLevel.PUBLIC.code(), null, null, null);
    }
    public KbDocument upload(MultipartFile file, String visibility) throws Exception {
        return upload(file, visibility, null, null, null);
    }
    public KbDocument upload(MultipartFile file, String visibility, String site, String category) throws Exception {
        return upload(file, visibility, site, category, null);
    }
    /**
     * 上传资料并指定数据分级、内容分类与来源单位。
     * 公开与办公信息正常解析、切片并向量化；核心数据仅保留原件供管理员查阅，不切片也不向量化。
     */
    public KbDocument upload(MultipartFile file, String visibility, String site, String category, Long categoryId) throws Exception {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请选择文件");
        if (file.getSize() > 10L * 1024 * 1024) throw new IllegalArgumentException("文件不能超过 10MB");
        String level = visibility == null || visibility.isBlank() ? DataLevel.PUBLIC.code() : DataLevel.normalize(visibility);
        if (level == null) throw new IllegalArgumentException("数据分级只能是 PUBLIC、OFFICE 或 CORE");
        String normalizedCategory = category == null || category.isBlank() ? DataCategory.OTHER.code() : DataCategory.normalize(category);
        if (normalizedCategory == null) throw new IllegalArgumentException("内容分类不在字典内，请使用接口返回的分类代码");
        String normalizedSite = site == null || site.isBlank() ? null : site.trim();
        if (normalizedSite != null && normalizedSite.length() > 50) throw new IllegalArgumentException("来源单位名称过长");
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "document").replace('\\','/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (name.length() > 200) throw new IllegalArgumentException("文件名过长");
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!DocumentParser.isSupported(ext)) throw new IllegalArgumentException("仅支持 TXT、MD、文字版 PDF、DOC 和 DOCX");
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        Path path = dir.resolve(UUID.randomUUID() + "." + ext);
        KbDocument doc;
        try {
            file.transferTo(path);
            doc = base(name, ext.toUpperCase(), file.getSize(), path.toString(), null);
            doc.setVisibility(level);
            applyCategory(doc, normalizedCategory, categoryId);
            doc.setSourceSite(normalizedSite);
            documentMapper.insert(doc);
        } catch (Exception e) {
            try { Files.deleteIfExists(path); } catch (java.io.IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        schedule(doc.getId());
        return document(doc.getId());
    }
    /** 分类既可以传主键（管理页用），也可以传代码（脚本用）；两者都写，保证旧读法不失效。 */
    private void applyCategory(KbDocument doc, String code, Long categoryId) {
        if (categoryId != null) {
            var category = categoryMapper.selectById(categoryId);
            if (category == null) throw new IllegalArgumentException("分类不存在");
            doc.setCategoryId(category.getId());
            doc.setCategory(category.getCode() == null ? DataCategory.OTHER.code() : category.getCode());
            return;
        }
        String normalized = DataCategory.of(code);
        doc.setCategory(normalized);
        var matched = categoryMapper.selectOne(new LambdaQueryWrapper<KbCategory>().eq(KbCategory::getCode, normalized));
        if (matched != null) doc.setCategoryId(matched.getId());
    }

    /** 仅调整分级（保留分类与来源单位）。 */
    public KbDocument updateVisibility(Long id, String visibility) {
        return updateMeta(id, visibility, null, null);
    }
    /**
     * 同时更新分级、分类与来源单位。
     * <ul>
     *   <li>PUBLIC 与 OFFICE 之间切换：保留已有切片，立即生效；</li>
     *   <li>切换为 CORE：物理清理切片与向量，仅保留原件供管理员查阅；</li>
     *   <li>从 CORE 切回 PUBLIC/OFFICE：自动触发切片与向量化，恢复可检索状态。</li>
     * </ul>
     */
    public KbDocument updateMeta(Long id, String visibility, String category, String site) {
        return updateMeta(id, visibility, category, site, null);
    }
    public KbDocument updateMeta(Long id, String visibility, String category, String site, Long categoryId) {
        String level = DataLevel.normalize(visibility);
        if (level == null) throw new IllegalArgumentException("数据分级只能是 PUBLIC、OFFICE 或 CORE");
        String normalizedCategory = category == null ? null : DataCategory.normalize(category);
        if (category != null && normalizedCategory == null) throw new IllegalArgumentException("内容分类不在字典内");
        String normalizedSite = site == null ? null : (site.isBlank() ? null : site.trim());
        if (normalizedSite != null && normalizedSite.length() > 50) throw new IllegalArgumentException("来源单位名称过长");
        var doc = document(id);
        String oldLevel = DataLevel.of(doc.getVisibility());
        boolean toCore = DataLevel.CORE.code().equals(level);
        boolean fromCoreToSearchable = DataLevel.CORE.code().equals(oldLevel) && !toCore;
        boolean needReindex = fromCoreToSearchable && (doc.getChunkCount() == null || doc.getChunkCount() == 0)
            && !Set.of(KbDocument.PENDING, KbDocument.PARSING, KbDocument.EMBEDDING, KbDocument.ARCHIVED).contains(doc.getStatus());

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var update = new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, doc.getId()).set(KbDocument::getVisibility, level);
            if (categoryId != null || normalizedCategory != null) {
                KbDocument probe = new KbDocument();
                applyCategory(probe, normalizedCategory, categoryId);
                update.set(KbDocument::getCategory, probe.getCategory());
                if (probe.getCategoryId() != null) update.set(KbDocument::getCategoryId, probe.getCategoryId());
            }
            if (site != null) update.set(KbDocument::getSourceSite, normalizedSite);
            if (toCore) {
                chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, doc.getId()));
                update.set(KbDocument::getChunkCount, 0)
                    .set(KbDocument::getEmbeddingSignature, null);
            } else if (needReindex) {
                update.set(KbDocument::getStatus, KbDocument.PENDING)
                    .set(KbDocument::getErrorMsg, null);
            }
            documentMapper.update(null, update);
        });
        if (needReindex) schedule(doc.getId());
        return document(id);
    }

    /**
     * 归档或恢复资料（时效性治理）：
     * <ul>
     *   <li>归档（ARCHIVED）：保留切片与原文留档，但从前台公开资料列表及 RAG 问答检索中剔除，防止旧年份文件干扰当期问答；</li>
     *   <li>恢复（READY）：若已有匹配当前向量模型的切片则立即恢复可检索状态，否则自动触发重建索引。</li>
     * </ul>
     */
    public KbDocument updateArchiveStatus(Long id, boolean archived) {
        var doc = document(id);
        if (Set.of(KbDocument.PENDING, KbDocument.PARSING, KbDocument.EMBEDDING).contains(doc.getStatus())) {
            throw new ApiException(409, "文档正在处理中，请稍后操作");
        }
        if (archived) {
            documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, doc.getId())
                .set(KbDocument::getStatus, KbDocument.ARCHIVED)
                .set(KbDocument::getErrorMsg, null));
            return document(id);
        }
        boolean isCore = DataLevel.CORE.code().equals(DataLevel.of(doc.getVisibility()));
        boolean hasValidChunks = doc.getChunkCount() != null && doc.getChunkCount() > 0
            && embedding.signature().equals(doc.getEmbeddingSignature());
        if (isCore || hasValidChunks) {
            documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, doc.getId())
                .set(KbDocument::getStatus, KbDocument.READY)
                .set(KbDocument::getErrorMsg, null));
            return document(id);
        }
        documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
            .eq(KbDocument::getId, doc.getId())
            .set(KbDocument::getStatus, KbDocument.PENDING)
            .set(KbDocument::getErrorMsg, null));
        schedule(doc.getId());
        return document(id);
    }

    public record BatchResult(int total, int succeeded, int failed, List<String> errors) {}

    /** 批量操作资料：改分级 / 改分类与部门 / 归档与恢复 / 重建索引 / 删除。 */
    public BatchResult batchOperate(List<Long> ids, String action, String visibility, Long categoryId, String site) {
        if (ids == null || ids.isEmpty()) throw new IllegalArgumentException("请先选择要操作的资料");
        String act = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
        if (!List.of("SET_VISIBILITY", "SET_META", "ARCHIVE", "UNARCHIVE", "REINDEX", "DELETE").contains(act)) {
            throw new IllegalArgumentException("不支持的批量操作：" + action);
        }
        if ("SET_VISIBILITY".equals(act) && DataLevel.normalize(visibility) == null) {
            throw new IllegalArgumentException("数据分级只能是 PUBLIC、OFFICE 或 CORE");
        }
        if ("SET_META".equals(act) && visibility != null && !visibility.isBlank() && DataLevel.normalize(visibility) == null) {
            throw new IllegalArgumentException("数据分级只能是 PUBLIC、OFFICE 或 CORE");
        }
        if (site != null && site.trim().length() > 50) {
            throw new IllegalArgumentException("来源单位名称过长");
        }
        List<Long> uniqueIds = ids.stream().filter(Objects::nonNull).distinct().toList();
        int succeeded = 0;
        List<String> errors = new ArrayList<>();
        for (Long id : uniqueIds) {
            try {
                switch (act) {
                    case "SET_VISIBILITY" -> updateVisibility(id, visibility);
                    case "SET_META" -> {
                        String level = (visibility != null && !visibility.isBlank()) ? visibility : document(id).getVisibility();
                        updateMeta(id, level, null, site, categoryId);
                    }
                    case "ARCHIVE" -> updateArchiveStatus(id, true);
                    case "UNARCHIVE" -> updateArchiveStatus(id, false);
                    case "REINDEX" -> reindex(id);
                    case "DELETE" -> deleteDocument(id);
                }
                succeeded++;
            } catch (Exception e) {
                errors.add("文档 " + id + "：" + e.getMessage());
            }
        }
        return new BatchResult(uniqueIds.size(), succeeded, errors.size(), errors);
    }
    private void schedule(Long id) {
        try { executor.execute(() -> processDocument(id)); }
        catch (RuntimeException e) {
            documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, id).eq(KbDocument::getStatus, KbDocument.PENDING)
                .set(KbDocument::getStatus, KbDocument.FAILED).set(KbDocument::getErrorMsg, "处理队列已满，请稍后重试"));
        }
    }
    public void processDocument(Long id) {
        try (var lease = operationLocks.acquire(id)) { processDocumentLocked(id); }
    }
    private void processDocumentLocked(Long id) {
        KbDocument doc = documentMapper.selectById(id);
        if (doc == null || !KbDocument.PENDING.equals(doc.getStatus())) return;
        try {
            doc.setStatus(KbDocument.PARSING); documentMapper.updateById(doc);
            List<DocumentParser.PageText> pages = parser.parsePages(doc.getFilePath());
            int chars = pages.stream().mapToInt(p -> p.text().length()).sum();
            if (chars < 10) throw new IllegalArgumentException("未提取到有效文字，请使用文字版 PDF、TXT/MD 或未加密的 Word 文档，扫描件暂不支持");
            // 核心数据不切片、不向量化，仅保留原文档供管理员在资料管理中人工查阅
            if (DataLevel.CORE.code().equals(DataLevel.of(doc.getVisibility()))) {
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, doc.getId()));
                    documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                        .eq(KbDocument::getId, doc.getId())
                        .set(KbDocument::getChunkCount, 0)
                        .set(KbDocument::getCharCount, chars)
                        .set(KbDocument::getStatus, KbDocument.READY)
                        .set(KbDocument::getErrorMsg, null)
                        .set(KbDocument::getEmbeddingSignature, null));
                });
                return;
            }
            KbKnowledgeBase kb = kbMapper.selectById(doc.getKbId());
            String strategy = splitStrategy(kb);
            int chunkSize = chunkSize(kb);
            int chunkOverlap = chunkOverlap(kb, chunkSize);
            List<KbChunk> chunks = new ArrayList<>();
            for (var page : pages) {
                var pieces = splitter.splitToChunks(page.text(), doc.getKbId(), id, strategy, chunkSize, chunkOverlap);
                if ((long) chunks.size() + pieces.size() > TextSplitter.MAX_CHUNKS)
                    throw new IllegalArgumentException("文档片段超过5000个，请拆分资料或减小重叠后上传");
                for (var c : pieces) { c.setPageNo(page.pageNo()); c.setChunkIndex(chunks.size()); chunks.add(c); }
            }
            storeChunks(doc, chunks, chars);
        } catch (Exception e) {
            log.warn("文档处理失败 id={}", id, e);
            doc.setStatus(KbDocument.FAILED);
            doc.setErrorMsg("处理失败：" + truncate(e.getMessage(), 350));
            documentMapper.updateById(doc);
        }
    }
    private void storeChunks(KbDocument doc, List<KbChunk> chunks, int chars) {
        if (chunks.isEmpty()) throw new IllegalArgumentException("文档没有可用内容");
        doc.setStatus(KbDocument.EMBEDDING); documentMapper.updateById(doc);
        String signature = embedding.signature();
        var vectors = embedding.embedBatch(chunks.stream().map(KbChunk::getContent).toList());
        if (vectors.size() != chunks.size()) throw new IllegalStateException("向量数量与文档块不一致");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, doc.getId()));
            for (int i = 0; i < chunks.size(); i++) {
                KbChunk chunk = chunks.get(i);
                chunk.setEmbedding(embedding.toJson(vectors.get(i))); chunk.setDim(vectors.get(i).length);
                chunk.setCreateTime(LocalDateTime.now()); chunkMapper.insert(chunk);
            }
            doc.setChunkCount(chunks.size()); doc.setCharCount(chars); doc.setStatus(KbDocument.READY); doc.setErrorMsg(null);
            doc.setEmbeddingSignature(signature);
            // Explicitly clear previous errors because updateById ignores null fields.
            documentMapper.update(doc, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, doc.getId()).set(KbDocument::getErrorMsg, null));
        });
    }
    public void deleteDocument(Long id) throws Exception {
        try (var lease = operationLocks.tryAcquire(id)) { deleteDocumentLocked(id); }
    }
    private void deleteDocumentLocked(Long id) throws Exception {
        var doc = document(id);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, id));
            documentMapper.deleteById(id);
        });
        if (doc.getFilePath() != null) {
            Path path = Paths.get(doc.getFilePath()).toAbsolutePath().normalize();
            if (path.startsWith(Paths.get(uploadDir).toAbsolutePath().normalize())) Files.deleteIfExists(path);
        }
    }
    public void reindex(Long id) {
        try (var lease = operationLocks.tryAcquire(id)) {
            var doc = document(id);
            if (Set.of(KbDocument.PENDING, KbDocument.PARSING, KbDocument.EMBEDDING).contains(doc.getStatus()))
                throw new ApiException(409, "文档正在处理中");
            documentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getId, id).set(KbDocument::getStatus, KbDocument.PENDING).set(KbDocument::getErrorMsg, null));
            schedule(id);
        }
    }
    public KbDocument deposit(String title, String content) {
        return createKnowledgeDocument(null, null, title, content);
    }
    public KbDocument depositFromTicket(Long ticketId, Long operatorId, String title, String content) {
        if (ticketId == null) throw new IllegalArgumentException("缺少来源工单");
        return createKnowledgeDocument(ticketId, operatorId, title, content);
    }
    private KbDocument createKnowledgeDocument(Long ticketId, Long operatorId, String title, String content) {
        if (title == null || title.isBlank() || title.length() > 100 || content == null || content.isBlank() || content.length() > 10000)
            throw new IllegalArgumentException("请填写标题（最多100字）和标准答案（最多10000字）");
        if (ticketId != null && documentMapper.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getSourceTicketId, ticketId)) > 0)
            throw new ApiException(409, "该工单已有知识条目，请在资料管理中查看");
        String text = "【问题】" + title.trim() + "\n\n【解答】" + content.trim();
        Path path = null;
        KbDocument doc = null;
        boolean inserted = false;
        try {
            Path dir = Paths.get(uploadDir).toAbsolutePath().normalize(); Files.createDirectories(dir);
            path = dir.resolve(UUID.randomUUID() + ".txt");
            Files.writeString(path, text, StandardCharsets.UTF_8);
            doc = base(title + ".txt", "TXT", Files.size(path), path.toString(), ticketId);
            registrar.register(doc, operatorId);
            inserted = true;
            processDocument(doc.getId());
            doc = document(doc.getId());
            return doc;
        } catch (Exception e) {
            if (!inserted && path != null) {
                try { Files.deleteIfExists(path); }
                catch (java.io.IOException cleanupError) { log.warn("清理未入库的资料文件失败", cleanupError); }
            }
            if (e instanceof org.springframework.dao.DuplicateKeyException)
                throw new ApiException(409, "该工单已有知识条目，请在资料管理中查看");
            if (e instanceof ApiException api) throw api;
            throw new IllegalStateException("知识入库失败，请检查模型配置，在资料管理中重试");
        }
    }
    public Map<String,Object> searchTest(String q, String strategy, Integer topK) {
        return searchTest(q, strategy, topK, null);
    }
    /**
     * 检索测试。管理视角默认检索全部分级（含核心数据），便于做分级对照实验；
     * 传 PUBLIC / OFFICE 可模拟游客或登录用户实际能看到的范围。
     */
    public Map<String,Object> searchTest(String q, String strategy, Integer topK, String level) {
        if (!Set.of("VECTOR", "KEYWORD", "HYBRID", "BM25_RRF").contains(strategy)) throw new IllegalArgumentException("不支持该检索策略");
        Long kbId = getDefaultKbId();
        KbKnowledgeBase kb = getById(kbId);
        int limit = topK == null ? topK(kb) : topK;
        if (limit < 1 || limit > 20) throw new IllegalArgumentException("返回条数需为1至20");
        var scope = scopeOf(level);
        var refs = retriever.search(kbId, q, strategy, limit, scope);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("strategy", strategy); result.put("topK", limit); result.put("scope", scope);
        result.put("results", refs.stream().map(r -> Map.of(
            "chunkId", r.getChunkId(), "docName", r.getDocName(), "content", r.getContent(),
            "score", r.getFinalScore(), "visibility", DataLevel.of(r.getChunk().getVisibility()))).toList());
        return result;
    }

    /** 同题四路对比：一次对同一问题运行 HYBRID / VECTOR / KEYWORD / BM25_RRF，便于对比召回效果与耗时。 */
    public Map<String, Object> searchCompare(String q, Integer topK, String level) {
        Long kbId = getDefaultKbId();
        KbKnowledgeBase kb = getById(kbId);
        int limit = topK == null ? topK(kb) : topK;
        if (limit < 1 || limit > 20) throw new IllegalArgumentException("返回条数需为1至20");
        var scope = scopeOf(level);
        List<String> order = List.of("HYBRID", "VECTOR", "KEYWORD", "BM25_RRF");
        List<Map<String, Object>> strategies = new ArrayList<>();
        for (String strat : order) {
            long t0 = System.nanoTime();
            var refs = retriever.search(kbId, q, strat, limit, scope);
            long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("strategy", strat);
            item.put("latencyMs", ms);
            item.put("results", refs.stream().map(r -> Map.of(
                "chunkId", r.getChunkId(), "docName", r.getDocName(), "content", r.getContent(),
                "score", r.getFinalScore(), "visibility", DataLevel.of(r.getChunk().getVisibility()))).toList());
            strategies.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("question", q);
        out.put("topK", limit);
        out.put("scope", scope);
        out.put("strategies", strategies);
        return out;
    }
    /** 检索测试的分级口径：不传或 ALL 表示管理视角全部分级。 */
    private List<String> scopeOf(String level) {
        if (level == null || level.isBlank() || "ALL".equalsIgnoreCase(level)) return DataLevel.all();
        String normalized = DataLevel.normalize(level);
        if (normalized == null) throw new IllegalArgumentException("分级筛选只能是 ALL、PUBLIC、OFFICE 或 CORE");
        return List.of(normalized);
    }
    // Knowledge-base level values take precedence; yml values are only defaults.
    private String splitStrategy(KbKnowledgeBase kb) {
        String configured = kb == null ? null : kb.getSplitStrategy();
        return configured == null || configured.isBlank() ? props.getSplitStrategy() : configured.toUpperCase(Locale.ROOT);
    }
    private int chunkSize(KbKnowledgeBase kb) {
        Integer configured = kb == null ? null : kb.getChunkSize();
        return configured == null || configured <= 0 ? props.getChunkSize() : configured;
    }
    private int chunkOverlap(KbKnowledgeBase kb, int size) {
        Integer configured = kb == null ? null : kb.getChunkOverlap();
        int overlap = configured == null || configured < 0 ? props.getChunkOverlap() : configured;
        return Math.min(overlap, Math.max(0, size - 1));
    }
    private int topK(KbKnowledgeBase kb) {
        Integer configured = kb == null ? null : kb.getTopK();
        return configured == null || configured <= 0 ? props.getTopK() : configured;
    }
    private KbDocument base(String name, String type, long size, String path, Long ticketId) {
        KbDocument doc = new KbDocument(); doc.setKbId(getDefaultKbId()); doc.setFileName(name);
        doc.setFileType(type); doc.setFileSize(size); doc.setFilePath(path); doc.setStatus(KbDocument.PENDING);
        doc.setSourceType(ticketId == null ? KbDocument.SRC_UPLOAD : KbDocument.SRC_TICKET);
        doc.setSourceTicketId(ticketId); doc.setChunkCount(0); doc.setCharCount(0); doc.setUploadTime(LocalDateTime.now());
        doc.setVisibility(DataLevel.PUBLIC.code());
        doc.setCategory(DataCategory.OTHER.code());
        return doc;
    }
    private KbDocument document(Long id) {
        var doc = documentMapper.selectById(id);
        if (doc == null || !doc.getKbId().equals(getDefaultKbId())) throw new ApiException(404, "文档不存在");
        return doc;
    }
    public KbDocument forDisplay(KbDocument doc) {
        doc.setFilePath(null);
        doc.setHasPdf(pdfPath(doc) != null);
        boolean isCore = DataLevel.CORE.code().equals(DataLevel.of(doc.getVisibility()));
        if (!isCore && KbDocument.READY.equals(doc.getStatus()) && !embedding.signature().equals(doc.getEmbeddingSignature())) {
            doc.setStatus("STALE"); doc.setErrorMsg("索引模型与当前配置不一致或缺少模型标识，请重建索引");
        }
        doc.setEmbeddingSignature(null);
        return doc;
    }
    private String truncate(String text, int n) { return text == null ? "未知错误" : text.substring(0, Math.min(n,text.length())); }
}

