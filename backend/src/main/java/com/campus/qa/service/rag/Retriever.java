package com.campus.qa.service.rag;

import cn.hutool.core.util.StrUtil;
import com.campus.qa.config.RagProperties;
import com.campus.qa.entity.DataLevel;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 单知识库检索：向量余弦相似度或关键词覆盖率，分别计算并返回 Top-k。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Retriever {

    private final KbChunkMapper chunkMapper;
    private final EmbeddingService embeddingService;
    private final RagProperties ragProps;

    /**
     * LangChain4j 向量库：仅当 app.rag.engine=langchain4j 时由 LangChain4jConfig 装配。
     * 用字段注入而非构造器参数，是为了不改变既有的构造签名与既有单测。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private KbChunkEmbeddingStore langChain4jStore;

    @org.springframework.beans.factory.annotation.Value("${app.rag.engine:legacy}")
    private String engine = "legacy";

    /** 测试缝：切换到 LangChain4j 分支（生产环境由 app.rag.engine 决定）。 */
    void useLangChain4jStore(KbChunkEmbeddingStore store) {
        this.langChain4jStore = store;
        this.engine = "langchain4j";
    }

    /** 检索结果项 */
    @Data
    @AllArgsConstructor
    public static class ScoredChunk {
        private KbChunk chunk;
        /** 向量相似度 [0,1] */
        private double vectorScore;
        /** 关键词覆盖率 [0,1] */
        private double keywordScore;
        /** 最终得分 */
        private double finalScore;
        /** 排名，从 1 开始 */
        private int rank;

        public Long getChunkId()   { return chunk.getId(); }
        public String getContent() { return chunk.getContent(); }
        public String getDocName() { return chunk.getDocName(); }
        public Integer getPageNo() { return chunk.getPageNo(); }
    }

    public List<ScoredChunk> search(Long kbId, String question, String strategy, Integer topK) {
        return search(kbId, question, strategy, topK, DataLevel.retrievableFor(false));
    }

    /**
     * 按数据分级检索：只返回调用方有权看到的分级，核心数据永不进入问答上下文。
     *
     * @param visibilities 允许检索的分级集合，见 {@link DataLevel#retrievableFor(boolean)}
     */
    public List<ScoredChunk> search(Long kbId, String question, String strategy, Integer topK,
                                    java.util.Collection<String> visibilities) {
        long start = System.currentTimeMillis();
        String selected = StrUtil.isBlank(strategy) ? "VECTOR" : strategy.toUpperCase(Locale.ROOT);
        if (!Set.of("VECTOR", "KEYWORD", "HYBRID", "BM25_RRF").contains(selected))
            throw new IllegalArgumentException("不支持该检索策略");
        int limit = topK == null ? ragProps.getTopK() : topK;
        if (limit < 1 || limit > 20) throw new IllegalArgumentException("返回条数需为1至20");
        if (StrUtil.isBlank(question) || question.length() > 2000)
            throw new IllegalArgumentException("问题需为1至2000字");
        boolean vectorSearch = !"KEYWORD".equals(selected);
        boolean keywordSearch = !"VECTOR".equals(selected);
        if (langChain4jStore != null && "langchain4j".equalsIgnoreCase(engine) && vectorSearch && !"BM25_RRF".equals(selected))
            return searchWithLangChain4j(kbId, question, selected, limit, visibilities);
        // 两种策略保留相同的资料过滤；关键词查询不读取向量列。
        List<KbChunk> chunks = filterByVisibility(
            chunkMapper.selectReadyChunks(kbId, embeddingService.signature(), vectorSearch), visibilities);
        if (chunks.isEmpty()) return List.of();
        float[] queryVector = vectorSearch ? embeddingService.embed(question) : null;
        Set<String> queryTerms = keywordSearch ? extractTerms(question) : Set.of();
        List<ScoredChunk> scored = new ArrayList<>(chunks.size());
        for (KbChunk chunk : chunks) {
            double vectorScore = vectorSearch ? vectorScore(queryVector, chunk) : 0;
            double keywordScore = keywordSearch ? keywordCoverage(queryTerms, chunk.getContent()) : 0;
            scored.add(new ScoredChunk(chunk, vectorScore, keywordScore,
                "HYBRID".equals(selected) && !queryTerms.isEmpty() ? 0.5 * vectorScore + 0.5 * keywordScore :
                    vectorSearch ? vectorScore : keywordScore, 0));
        }
        if ("BM25_RRF".equals(selected)) Bm25Rrf.fuse(scored, Bm25Rrf.scores(question, scored));
        scored.sort(Comparator.comparingDouble(ScoredChunk::getFinalScore).reversed());
        List<ScoredChunk> result = new ArrayList<>(scored.subList(0, Math.min(limit, scored.size())));
        for (int i = 0; i < result.size(); i++) result.get(i).setRank(i + 1);
        log.debug("检索完成: kb={}, strategy={}, 候选 {} -> 返回 {}, 耗时 {} ms",
            kbId, selected, chunks.size(), result.size(), System.currentTimeMillis() - start);
        return result;
    }

    /**
     * LangChain4j 检索分支（app.rag.engine=langchain4j）。
     *
     * 向量来源换成框架的 EmbeddingStore 适配器，打分口径与原实现保持一致：
     * VECTOR 直接用检索器相似度；HYBRID 对全部候选块叠加关键词覆盖率，仍为 0.5/0.5。
     */
    private List<ScoredChunk> searchWithLangChain4j(Long kbId, String question, String selected, int limit) {
        return searchWithLangChain4j(kbId, question, selected, limit, DataLevel.retrievableFor(false));
    }

    private List<ScoredChunk> searchWithLangChain4j(Long kbId, String question, String selected, int limit,
                                                    java.util.Collection<String> visibilities) {
        long start = System.currentTimeMillis();
        boolean hybrid = "HYBRID".equals(selected);
        Set<String> queryTerms = hybrid ? extractTerms(question) : Set.of();
        int candidateLimit = hybrid ? Integer.MAX_VALUE : Math.min(limit * 4, 60);
        dev.langchain4j.rag.content.retriever.ContentRetriever contentRetriever = query ->
            langChain4jStore.searchForKb(kbId, () -> embeddingService.embed(query.text()), candidateLimit, 0)
                .matches().stream().map(match -> dev.langchain4j.rag.content.Content.from(match.embedded(),
                    java.util.Map.of(dev.langchain4j.rag.content.ContentMetadata.SCORE, match.score())))
                .toList();
        var contents = contentRetriever.retrieve(dev.langchain4j.rag.query.Query.from(question));
        List<ScoredChunk> scored = new ArrayList<>(contents.size());
        for (var content : contents) {
            var metadata = content.textSegment().metadata();
            KbChunk chunk = new KbChunk();
            Long id = metadata.getLong(KbChunkEmbeddingStore.META_CHUNK_ID);
            chunk.setId(id == null ? -1L : id);
            chunk.setContent(content.textSegment().text());
            chunk.setDocId(metadata.getLong(KbChunkEmbeddingStore.META_DOC_ID));
            chunk.setDocName(metadata.getString(KbChunkEmbeddingStore.META_DOC_NAME));
            chunk.setPageNo(metadata.getInteger(KbChunkEmbeddingStore.META_PAGE_NO));
            chunk.setVisibility(metadata.getString(KbChunkEmbeddingStore.META_VISIBILITY));
            if (!isVisible(chunk, visibilities)) continue;
            double vectorScore = ((Number) content.metadata().get(dev.langchain4j.rag.content.ContentMetadata.SCORE)).doubleValue();
            double keywordScore = hybrid ? keywordCoverage(queryTerms, chunk.getContent()) : 0;
            double finalScore = hybrid && !queryTerms.isEmpty()
                ? 0.5 * vectorScore + 0.5 * keywordScore : vectorScore;
            scored.add(new ScoredChunk(chunk, vectorScore, keywordScore, finalScore, 0));
        }
        scored.sort(Comparator.comparingDouble(ScoredChunk::getFinalScore).reversed());
        List<ScoredChunk> result = new ArrayList<>(scored.subList(0, Math.min(limit, scored.size())));
        for (int i = 0; i < result.size(); i++) result.get(i).setRank(i + 1);
        log.debug("LangChain4j 检索完成: kb={}, strategy={}, 候选 {} -> 返回 {}, 耗时 {} ms",
            kbId, selected, contents.size(), result.size(), System.currentTimeMillis() - start);
        return result;
    }

    /**
     * 分级过滤：未标注分级的存量块按公开处理，否则升级后老库会整库检索不到。
     * 核心数据（CORE）不在任何角色的可检索集合内，因此不会进入问答上下文。
     */
    private List<KbChunk> filterByVisibility(List<KbChunk> chunks, java.util.Collection<String> visibilities) {
        if (chunks == null || chunks.isEmpty() || visibilities == null) return chunks == null ? List.of() : chunks;
        return chunks.stream().filter(c -> isVisible(c, visibilities)).toList();
    }

    private boolean isVisible(KbChunk chunk, java.util.Collection<String> visibilities) {
        if (visibilities == null || visibilities.isEmpty()) return false;
        String level = DataLevel.of(chunk.getVisibility());
        return visibilities.contains(level);
    }

    private double vectorScore(float[] queryVector, KbChunk chunk) {        if (StrUtil.isBlank(chunk.getEmbedding())) return 0;
        try {
            return Math.max(0, cosine(queryVector, embeddingService.fromJson(chunk.getEmbedding())));
        } catch (Exception e) {
            log.warn("块 {} 的向量解析失败: {}", chunk.getId(), e.getMessage());
            return 0;
        }
    }

    /**
     * 余弦相似度：cos = (A·B) / (|A| × |B|)
     *
     * 取值范围 [-1, 1]，文本向量通常落在 [0, 1]。
     */
    private double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) {
            return 0;
        }
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot   += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * 关键词覆盖率 = 命中的查询词数 / 查询词总数
     *
     * 中文使用字符二元组，英文和数字按词切分；未考虑词频与逆文档频率。
     */
    private double keywordCoverage(Set<String> queryTerms, String content) {
        if (queryTerms.isEmpty() || StrUtil.isBlank(content)) return 0;
        String lowerContent = content.toLowerCase(Locale.ROOT);
        long hits = queryTerms.stream().filter(lowerContent::contains).count();
        return (double) hits / queryTerms.size();
    }

    /**
     * 简易分词：中文按 2-gram 切分 + 英文/数字按词切分，过滤停用词
     */
    private Set<String> extractTerms(String text) {
        Set<String> terms = new HashSet<>();
        String cleaned = text.replaceAll("[\\p{Punct}\\s]+", "").toLowerCase(Locale.ROOT);

        // 中文 2-gram
        for (int i = 0; i + 2 <= cleaned.length(); i++) {
            String gram = cleaned.substring(i, i + 2);
            if (isChinese(gram) && !STOP_WORDS.contains(gram)) {
                terms.add(gram);
            }
        }
        // 英文/数字单词
        for (String w : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (w.length() >= 2 && !STOP_WORDS.contains(w)) {
                terms.add(w);
            }
        }
        return terms;
    }

    private boolean isChinese(String s) {
        return s.chars().allMatch(c -> c >= 0x4E00 && c <= 0x9FFF);
    }

    /** 极简停用词表，可按需扩充 */
    private static final Set<String> STOP_WORDS = Set.of(
            "什么", "怎么", "如何", "哪些", "可以", "是否", "需要", "请问", "一下",
            "的", "了", "是", "在", "和", "与", "我", "你", "他", "它",
            "the", "a", "an", "is", "are", "of", "to", "and", "or", "how", "what"
    );

}
