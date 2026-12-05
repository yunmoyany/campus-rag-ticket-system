package com.campus.qa.config;

import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.rag.EmbeddingService;
import com.campus.qa.service.rag.KbChunkEmbeddingStore;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * LangChain4j 装配（API 档）。
 *
 * 开关：app.rag.engine=langchain4j（等价环境变量 APP_RAG_ENGINE=langchain4j），默认 legacy。
 *
 * 选 API 档的原因：向量继续由云端 OpenAI 兼容接口（通义 text-embedding-v4，1024 维）产出，
 * 维度与模型签名和现有索引一致，切换引擎不需要重建 535 个块的索引；
 * 本地 BGE（512 维）留作后续对照实验，不在本档启用。
 *
 * 本类只装配"模型 + 向量库"两个底层件；检索编排仍走 Retriever 的 langchain4j 分支，
 * 引用校验、拒答、评估日志等业务逻辑不受影响。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.rag.engine", havingValue = "langchain4j")
public class LangChain4jConfig {

    private final LlmProperties llm;

    /**
     * 向量模型：与原有 hutool 实现调用的是同一个 OpenAI 兼容 /embeddings 接口，
     * 因此 signature()（地址+模型+维度 的 SHA-256）不变，已有向量继续有效。
     */
    @Bean
    public EmbeddingModel langChain4jEmbeddingModel() {
        var builder = OpenAiEmbeddingModel.builder()
            .baseUrl(llm.getEmbedBaseUrl())
            .apiKey(llm.getEmbedApiKey())
            .modelName(llm.getEmbedModel())
            .timeout(Duration.ofMillis(llm.getTimeoutMs() == null ? 45000 : llm.getTimeoutMs()))
            .maxRetries(1)
            .logRequests(false)
            .logResponses(false);
        if (llm.isSendEmbeddingDimensions()) builder.dimensions(llm.getEmbedDim());
        EmbeddingModel model = builder.build();
        log.info("LangChain4j 向量模型已启用: {} ({} 维, baseUrl={})",
            llm.getEmbedModel(), llm.getEmbedDim(), llm.getEmbedBaseUrl());
        return model;
    }

    /**
     * 向量库：现有 kb_chunk 表的只读适配器，实现 LangChain4j 的 EmbeddingStore 接口。
     * 不引入 FAISS/Milvus/Redis，也不改变现有入库路径。
     */
    @Bean
    public KbChunkEmbeddingStore kbChunkEmbeddingStore(KbChunkMapper chunkMapper,
                                                       EmbeddingService embeddingService,
                                                       ObjectProvider<KnowledgeService> knowledge) {
        return new KbChunkEmbeddingStore(chunkMapper, embeddingService, knowledge);
    }
}
