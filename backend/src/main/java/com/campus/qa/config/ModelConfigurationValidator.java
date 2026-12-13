package com.campus.qa.config;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.URI;
@Component
@RequiredArgsConstructor
public class ModelConfigurationValidator {
    private final LlmProperties llm;
    private final RagProperties rag;
    @Value("${app.demo:false}") private boolean demo;
    @Value("${app.embedding.local:${app.demo:false}}") private boolean localEmbedding;
    @PostConstruct public void validate() {
        if (llm.getEmbedDim() == null || llm.getEmbedDim() < 1 || llm.getEmbedDim() > 8192)
            throw new IllegalArgumentException("EMBED_DIM 需在1至8192之间");
        if (llm.getEmbedBatchSize() == null || llm.getEmbedBatchSize() < 1 || llm.getEmbedBatchSize() > 10)
            throw new IllegalArgumentException("向量请求批次需在1至10之间");
        if (llm.getTimeoutMs() == null || llm.getTimeoutMs() < 1000 || llm.getTimeoutMs() > 60000)
            throw new IllegalArgumentException("模型请求超时需在1000至60000毫秒之间");
        if (rag.getChunkSize() < 50 || rag.getChunkSize() > 2000 || rag.getChunkOverlap() < 0 || rag.getChunkOverlap() >= rag.getChunkSize())
            throw new IllegalArgumentException("切分长度需为50至2000，且重叠长度需小于切分长度");
        if (demo) return;
        // 对话模型现已支持在「模型供应商」中动态配置，不强制启动时硬编码环境变量；若显式配置则校验格式与占位符。
        rejectPlaceholder(llm.getChatApiKey(), "LLM_API_KEY");
        if (llm.getChatBaseUrl() != null && !llm.getChatBaseUrl().isBlank()) {
            validateBaseUrl(llm.getChatBaseUrl(), "CHAT_BASE_URL");
        }
        if (!localEmbedding) {
            required(llm.getEmbedApiKey(),"EMBED_API_KEY"); required(llm.getEmbedModel(),"EMBED_MODEL");
            validateBaseUrl(llm.getEmbedBaseUrl(),"EMBED_BASE_URL");
        }
        if (llm.getThinkingType() != null && !llm.getThinkingType().isBlank() &&
            !java.util.Set.of("enabled","disabled").contains(llm.getThinkingType()))
            throw new IllegalArgumentException("CHAT_THINKING_TYPE 只能为空、enabled 或 disabled");
    }
    private void rejectPlaceholder(String text, String name) {
        if (text != null && (text.contains("请填写") || text.equals("sk-your-key")))
            throw new IllegalArgumentException("请在本地配置 " + name + "，不要把密钥写入代码");
    }
    private void required(String text, String name) {
        if (text == null || text.isBlank() || text.contains("请填写") || text.equals("sk-your-key"))
            throw new IllegalArgumentException("请在本地配置 " + name + "，不要把密钥写入代码");
    }
    public static void validateBaseUrl(String url,String name) {
        try {
            URI uri = URI.create(url.trim());
            if (!java.util.Set.of("https","http").contains(uri.getScheme()) || uri.getHost() == null ||
                uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null ||
                uri.getPath().matches(".*(/chat/completions|/embeddings)/?$")) throw new IllegalArgumentException();
        } catch (Exception e) { throw new IllegalArgumentException(name + " 应为不带端点、凭据或查询参数的 HTTP(S) 基础地址"); }
    }
}

