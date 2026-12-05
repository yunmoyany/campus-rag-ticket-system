package com.campus.qa.service.rag;

import cn.hutool.core.util.StrUtil;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.KnowledgeService;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * LangChain4j 的 EmbeddingStore 适配器：把已有 kb_chunk 表的向量暴露成框架可用的向量库。
 *
 * 这样做的原因：
 * 1. 现有 535 个块的向量存在 MySQL/H2 的 kb_chunk.embedding 中，重建代价低但没必要；
 * 2. LangChain4j 没有内置 MySQL EmbeddingStore（community-sql 只有会话记忆），
 *    自己实现接口比换存储后端更省事，也不需要额外部署 FAISS/Milvus；
 * 3. 实现 EmbeddingStore 接口后，可直接被 EmbeddingStoreContentRetriever、
 *    DefaultRetrievalAugmentor、ContentAggregator 等框架组件复用。
 *
 * 只读语义：写入仍由 KnowledgeService 的资料入库流程负责，
 * 因此 add/remove 相关方法显式抛 UnsupportedOperationException，避免两条写路径打架。
 */
@Slf4j
@RequiredArgsConstructor
public class KbChunkEmbeddingStore implements EmbeddingStore<TextSegment> {

    public static final String META_CHUNK_ID = "chunkId";
    public static final String META_DOC_ID = "docId";
    public static final String META_DOC_NAME = "docName";
    public static final String META_PAGE_NO = "pageNo";
    /** 数据分级，供检索层按角色过滤；核心数据不进入问答上下文。 */
    public static final String META_VISIBILITY = "visibility";

    private final KbChunkMapper chunkMapper;
    private final EmbeddingService embeddingService;
    /**
     * 延迟取默认知识库：KnowledgeService 依赖 Retriever，Retriever 依赖本类，
     * 构造期直接注入会形成环，ObjectProvider 把解析推迟到首次检索。
     */
    private final ObjectProvider<KnowledgeService> knowledge;

    @Override
    public EmbeddingSearchResult<TextSegment> search(EmbeddingSearchRequest request) {
        Long kbId = knowledge.getObject().getDefaultKbId();
        return searchForKb(kbId, request.queryEmbedding(), request.maxResults(), request.minScore());
    }

    /** 指定知识库的向量检索（评估接口与多知识库场景用）。 */
    public EmbeddingSearchResult<TextSegment> searchForKb(Long kbId, Embedding query,
                                                          int maxResults, double minScore) {
        return searchForKb(kbId, query == null ? null : query.vector(), maxResults, minScore);
    }

    /**
     * 余弦相似度检索，与原有 Retriever 使用同一批向量与同一套打分口径。
     *
     * @param queryVector 查询向量
     * @param maxResults  返回条数上限
     * @param minScore    最低相似度（含）
     */
    public EmbeddingSearchResult<TextSegment> searchForKb(Long kbId, float[] queryVector,
                                                          int maxResults, double minScore) {
        return searchForKb(kbId, () -> queryVector, maxResults, minScore);
    }

    /**
     * 延迟求值版本：知识库为空时不触发一次不必要的向量接口调用（与原 Retriever 行为一致）。
     */
    public EmbeddingSearchResult<TextSegment> searchForKb(Long kbId, java.util.function.Supplier<float[]> queryVector,
                                                          int maxResults, double minScore) {
        if (maxResults < 1) return new EmbeddingSearchResult<>(List.of());
        List<KbChunk> chunks = chunkMapper.selectReadyChunks(kbId, embeddingService.signature(), true);
        if (chunks.isEmpty()) return new EmbeddingSearchResult<>(List.of());
        float[] query = queryVector.get();
        if (query == null || query.length == 0) return new EmbeddingSearchResult<>(List.of());

        List<EmbeddingMatch<TextSegment>> matches = new ArrayList<>(chunks.size());
        for (KbChunk chunk : chunks) {
            float[] stored;
            try {
                stored = embeddingService.fromJson(chunk.getEmbedding());
            } catch (Exception e) {
                log.warn("块 {} 的向量解析失败: {}", chunk.getId(), e.getMessage());
                continue;
            }
            double score = Math.max(0, cosine(query, stored));
            if (score < minScore) continue;
            matches.add(new EmbeddingMatch<>(score, String.valueOf(chunk.getId()),
                Embedding.from(stored), toSegment(chunk)));
        }
        matches.sort(Comparator.comparingDouble(EmbeddingMatch<TextSegment>::score).reversed());
        if (matches.size() > maxResults) matches = new ArrayList<>(matches.subList(0, maxResults));
        return new EmbeddingSearchResult<>(matches);
    }

    private TextSegment toSegment(KbChunk chunk) {
        Metadata metadata = new Metadata()
            .put(META_CHUNK_ID, chunk.getId() == null ? -1L : chunk.getId())
            .put(META_DOC_ID, chunk.getDocId() == null ? -1L : chunk.getDocId());
        if (StrUtil.isNotBlank(chunk.getDocName())) metadata.put(META_DOC_NAME, chunk.getDocName());
        if (StrUtil.isNotBlank(chunk.getVisibility())) metadata.put(META_VISIBILITY, chunk.getVisibility());
        if (chunk.getPageNo() != null) metadata.put(META_PAGE_NO, chunk.getPageNo());
        return TextSegment.from(StrUtil.nullToEmpty(chunk.getContent()), metadata);
    }

    /** 与 Retriever#cosine 保持同一公式，保证两种引擎打分口径一致。 */
    private double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return 0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    // ---------------- 写入仍由 KnowledgeService 负责 ----------------

    @Override
    public String add(Embedding embedding) {
        throw new UnsupportedOperationException("向量写入由资料入库流程负责，请通过 KnowledgeService 上传资料");
    }

    @Override
    public void add(String id, Embedding embedding) {
        throw new UnsupportedOperationException("向量写入由资料入库流程负责，请通过 KnowledgeService 上传资料");
    }

    @Override
    public String add(Embedding embedding, TextSegment embedded) {
        throw new UnsupportedOperationException("向量写入由资料入库流程负责，请通过 KnowledgeService 上传资料");
    }

    @Override
    public List<String> addAll(List<Embedding> embeddings) {
        throw new UnsupportedOperationException("向量写入由资料入库流程负责，请通过 KnowledgeService 上传资料");
    }
}
