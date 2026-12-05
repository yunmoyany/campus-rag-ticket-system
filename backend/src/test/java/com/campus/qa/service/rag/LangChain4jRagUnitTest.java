package com.campus.qa.service.rag;

import com.campus.qa.config.LlmProperties;
import com.campus.qa.config.RagProperties;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.KnowledgeService;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * LangChain4j 接入点的纯单元测试：向量模型路径、签名稳定性、EmbeddingStore 适配器与检索分支。
 */
class LangChain4jRagUnitTest {

    /** 可编程的假向量模型：只实现 embedAll 与 dimension，不产生网络调用。 */
    static final class FakeEmbeddingModel implements EmbeddingModel {
        private final int dimension;
        private final Function<String, float[]> vectors;
        int calls;

        FakeEmbeddingModel(int dimension, Function<String, float[]> vectors) {
            this.dimension = dimension;
            this.vectors = vectors;
        }

        @Override
        public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
            calls++;
            return Response.from(segments.stream()
                .map(segment -> Embedding.from(vectors.apply(segment.text())))
                .toList());
        }

        @Override
        public int dimension() {
            return dimension;
        }
    }

    private LlmProperties llm(int dim) {
        LlmProperties props = new LlmProperties();
        props.setEmbedBaseUrl("https://example.test/v1");
        props.setEmbedModel("text-embedding-v4");
        props.setEmbedDim(dim);
        props.setEmbedApiKey("test-key");
        props.setEmbedBatchSize(2);
        return props;
    }

    @Test
    void embeddingUsesLangChain4jModelAndKeepsSignatureStable() {
        var service = new EmbeddingService(llm(4));
        // 切换引擎前先记录签名：它只由 地址+模型+维度 决定，与实现路径无关。
        String signatureBefore = service.signature();

        var fake = new FakeEmbeddingModel(4, text -> new float[]{text.length(), 1, 2, 3});
        service.useLangChain4jModel(fake);

        List<float[]> vectors = service.embedBatch(List.of("ab", "cde"));

        assertThat(vectors).hasSize(2);
        assertThat(vectors.get(0)).containsExactly(2f, 1f, 2f, 3f);
        assertThat(vectors.get(1)).containsExactly(3f, 1f, 2f, 3f);
        assertThat(fake.calls).isEqualTo(1); // 批量大小 2，两条文本一次提交
        assertThat(service.signature())
            .as("切到 LangChain4j 后签名必须不变，否则旧向量会被判为过期")
            .isEqualTo(signatureBefore);
    }

    @Test
    void langChain4jModelRespectsBatchSize() {
        var service = new EmbeddingService(llm(2)); // embed-batch-size=2
        var fake = new FakeEmbeddingModel(2, text -> new float[]{1, text.length()});
        service.useLangChain4jModel(fake);

        List<float[]> vectors = service.embedBatch(List.of("a", "b", "c", "d", "e"));

        assertThat(vectors).hasSize(5);
        assertThat(fake.calls).isEqualTo(3); // 2 + 2 + 1
    }

    @Test
    void dimensionMismatchFromLangChain4jModelIsRejected() {
        var service = new EmbeddingService(llm(4));
        service.useLangChain4jModel(new FakeEmbeddingModel(2, text -> new float[]{1, 1}));

        assertThatThrownBy(() -> service.embedBatch(List.of("x")))
            .hasMessageContaining("维度");
    }

    @Test
    void embeddingStoreAdapterRanksByCosineAndCarriesMetadata() {
        KbChunkMapper chunks = mock(KbChunkMapper.class);
        EmbeddingService embedding = mock(EmbeddingService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<KnowledgeService> knowledge = mock(ObjectProvider.class);

        when(embedding.signature()).thenReturn("sig");
        when(embedding.fromJson("aligned")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("orthogonal")).thenReturn(new float[]{0, 1});
        when(embedding.fromJson("broken")).thenThrow(new IllegalArgumentException("invalid vector"));
        when(chunks.selectReadyChunks(1L, "sig", true)).thenReturn(List.of(
            chunk(1L, 7L, "校园卡补办", "broken", 1, "补办指南.txt"),
            chunk(2L, 7L, "图书馆开放时间", "orthogonal", null, "图书馆.txt"),
            chunk(3L, 7L, "图书馆开放时间 08:00-22:00", "aligned", 3, "图书馆.txt")));

        var store = new KbChunkEmbeddingStore(chunks, embedding, knowledge);
        var result = store.searchForKb(1L, new float[]{1, 0}, 2, 0);

        assertThat(result.matches()).hasSize(2);
        assertThat(result.matches().get(0).score()).isEqualTo(1.0);
        assertThat(result.matches().get(0).embedded().text()).contains("08:00-22:00");
        assertThat(result.matches().get(0).embedded().metadata()
            .getLong(KbChunkEmbeddingStore.META_CHUNK_ID)).isEqualTo(3L);
        assertThat(result.matches().get(0).embedded().metadata()
            .getString(KbChunkEmbeddingStore.META_DOC_NAME)).isEqualTo("图书馆.txt");
        assertThat(result.matches().get(0).embedded().metadata()
            .getInteger(KbChunkEmbeddingStore.META_PAGE_NO)).isEqualTo(3);
        assertThat(result.matches().get(1).score()).isZero();
    }

    @Test
    void embeddingStoreDoesNotCallEmbeddingProviderWhenKnowledgeBaseIsEmpty() {
        KbChunkMapper chunks = mock(KbChunkMapper.class);
        EmbeddingService embedding = mock(EmbeddingService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<KnowledgeService> knowledge = mock(ObjectProvider.class);

        when(embedding.signature()).thenReturn("sig");
        when(chunks.selectReadyChunks(anyLong(), anyString(), org.mockito.ArgumentMatchers.eq(true)))
            .thenReturn(List.of());

        var store = new KbChunkEmbeddingStore(chunks, embedding, knowledge);
        var result = store.searchForKb(1L, new float[]{1, 0}, 3, 0);

        assertThat(result.matches()).isEmpty();
        org.mockito.Mockito.verify(embedding, org.mockito.Mockito.never()).embed(anyString());
    }

    @Test
    void embeddingStoreRejectsWritesBecauseIngestionOwnsThem() {
        var store = new KbChunkEmbeddingStore(mock(KbChunkMapper.class), mock(EmbeddingService.class),
            mock(ObjectProvider.class));

        assertThatThrownBy(() -> store.add(Embedding.from(new float[]{1, 0})))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessageContaining("KnowledgeService");
    }

    @Test
    void retrieverLangChain4jBranchScoresWithStore() {
        KbChunkMapper chunks = mock(KbChunkMapper.class);
        EmbeddingService embedding = mock(EmbeddingService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<KnowledgeService> knowledge = mock(ObjectProvider.class);

        when(embedding.signature()).thenReturn("sig");
        when(embedding.embed("图书馆开放时间")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("aligned")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("orthogonal")).thenReturn(new float[]{0, 1});
        when(chunks.selectReadyChunks(1L, "sig", true)).thenReturn(List.of(
            chunk(1L, 7L, "图书馆开放时间", "aligned", 1, "图书馆.txt"),
            chunk(2L, 7L, "校园卡补办", "orthogonal", 2, "补办.txt")));

        var store = new KbChunkEmbeddingStore(chunks, embedding, knowledge);
        var retriever = new Retriever(chunks, embedding, new RagProperties());
        retriever.useLangChain4jStore(store);

        var results = retriever.search(1L, "图书馆开放时间", "VECTOR", 2);

        assertThat(results).extracting(Retriever.ScoredChunk::getChunkId).containsExactly(1L, 2L);
        assertThat(results).extracting(Retriever.ScoredChunk::getRank).containsExactly(1, 2);
        assertThat(results.get(0).getFinalScore()).isEqualTo(1.0);
        assertThat(results.get(0).getKeywordScore()).isZero();
        assertThat(results.get(0).getDocName()).isEqualTo("图书馆.txt");
        assertThat(results.get(0).getPageNo()).isEqualTo(1);
    }

    private KbChunk chunk(long id, long docId, String content, String vector, Integer pageNo, String docName) {
        KbChunk chunk = new KbChunk();
        chunk.setId(id);
        chunk.setDocId(docId);
        chunk.setContent(content);
        chunk.setEmbedding(vector);
        chunk.setPageNo(pageNo);
        chunk.setDocName(docName);
        return chunk;
    }
}
