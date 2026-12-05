package com.campus.qa;

import com.campus.qa.entity.KbChunk;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.mapper.KbDocumentMapper;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.rag.EmbeddingService;
import com.campus.qa.service.rag.KbChunkEmbeddingStore;
import com.campus.qa.service.rag.Retriever;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * app.rag.engine=langchain4j 时的装配与检索验证（H2 内存库，不产生任何模型网络调用）。
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:lc4j-wiring;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.rag.engine=langchain4j",
    "app.llm.embed-api-key=lc4j-test-key",
    "jwt.secret=lc4j-test-secret-is-at-least-thirty-two-bytes",
    "app.upload-dir=./target/lc4j-test-uploads"
})
class LangChain4jWiringTest {

    @Autowired EmbeddingModel embeddingModel;
    @Autowired EmbeddingStore<TextSegment> embeddingStore;
    @Autowired EmbeddingService embeddingService;
    @Autowired KbChunkEmbeddingStore store;
    @Autowired Retriever retriever;
    @Autowired KnowledgeService knowledge;
    @Autowired KbDocumentMapper documents;
    @Autowired KbChunkMapper chunks;

    @Test
    void switchWiresLangChain4jModelAndStore() {
        assertThat(embeddingModel)
            .as("app.rag.engine=langchain4j 应装配 OpenAI 兼容的 LangChain4j 向量模型")
            .isInstanceOf(dev.langchain4j.model.openai.OpenAiEmbeddingModel.class);
        assertThat(embeddingStore).isSameAs(store);
        assertThat(store).isInstanceOf(EmbeddingStore.class);
    }

    @Test
    void storeSearchesSeededChunksThroughLangChain4jApi() {
        Long kbId = knowledge.getDefaultKbId();
        assertThat(kbId).isNotNull();

        KbDocument doc = new KbDocument();
        doc.setKbId(kbId);
        doc.setFileName("图书馆开放时间.txt");
        doc.setStatus(KbDocument.READY);
        doc.setEmbeddingSignature(embeddingService.signature());
        doc.setChunkCount(3);
        doc.setCharCount(60);
        documents.insert(doc);

        long aligned = insert(kbId, doc.getId(), 0, "图书馆开放时间 08:00-22:00", new float[]{1, 0, 0, 0}, 1);
        long halfWay = insert(kbId, doc.getId(), 1, "图书馆周末开放时间调整", new float[]{0.8f, 0.6f, 0, 0}, 2);
        insert(kbId, doc.getId(), 2, "校园卡补办流程", new float[]{0, 1, 0, 0}, null);

        var result = store.searchForKb(kbId, new float[]{1, 0, 0, 0}, 2, 0);

        assertThat(result.matches()).hasSize(2);
        assertThat(result.matches().get(0).embedded().metadata()
            .getLong(KbChunkEmbeddingStore.META_CHUNK_ID)).isEqualTo(aligned);
        assertThat(result.matches().get(0).score()).isGreaterThan(0.99);
        assertThat(result.matches().get(0).embedded().metadata()
            .getInteger(KbChunkEmbeddingStore.META_PAGE_NO)).isEqualTo(1);
        assertThat(result.matches().get(1).embedded().metadata()
            .getLong(KbChunkEmbeddingStore.META_CHUNK_ID)).isEqualTo(halfWay);
        assertThat(result.matches().get(1).score()).isCloseTo(0.8, org.assertj.core.data.Offset.offset(0.01));

        // 实现 EmbeddingStore 接口后，框架入口（默认知识库）同样可用
        var viaInterface = store.search(EmbeddingSearchRequest.builder()
            .queryEmbedding(Embedding.from(new float[]{1, 0, 0, 0}))
            .maxResults(3).minScore(0.0).build());
        assertThat(viaInterface.matches()).isNotEmpty();
    }

    @Test
    void retrieverHonoursEngineSwitchWithoutThrowing() {
        Long kbId = knowledge.getDefaultKbId();
        assertThatCode(() -> retriever.search(kbId, "图书馆开放时间", "VECTOR", 2))
            .doesNotThrowAnyException();
        assertThatCode(() -> retriever.search(kbId, "图书馆开放时间", "HYBRID", 2))
            .doesNotThrowAnyException();
    }

    private long insert(Long kbId, Long docId, int index, String content, float[] vector, Integer pageNo) {
        KbChunk chunk = new KbChunk();
        chunk.setKbId(kbId);
        chunk.setDocId(docId);
        chunk.setChunkIndex(index);
        chunk.setContent(content);
        chunk.setEmbedding(embeddingService.toJson(vector));
        chunk.setDim(vector.length);
        chunk.setCharCount(content.length());
        chunk.setPageNo(pageNo);
        chunks.insert(chunk);
        return chunk.getId();
    }
}
