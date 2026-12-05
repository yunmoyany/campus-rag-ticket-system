package com.campus.qa.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 大模型 / 向量模型配置
 * 对应 application.yml 中的 app.llm.*
 */
@Data
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {

    /** 对话接口地址（OpenAI 兼容），如 https://dashscope.aliyuncs.com/compatible-mode/v1 */
    private String chatBaseUrl;
    private String chatModel;
    @lombok.ToString.Exclude private String chatApiKey;

    /** 向量接口地址（OpenAI 兼容） */
    private String embedBaseUrl;
    private String embedModel;
    @lombok.ToString.Exclude private String embedApiKey;
    private boolean sendEmbeddingDimensions = true;
    /** 向量维度，用于校验与建库 */
    private Integer embedDim = 1024;
    /** 单次请求最多提交多少条文本 */
    private Integer embedBatchSize = 10;

    private Double temperature = 0.3;
    private String thinkingType;
    private Integer maxTokens = 1024;
    private Integer timeoutMs = 60000;
    /** Optional HTTP proxy for the legacy model client; unset means direct connection. */
    private String proxyHost;
    private Integer proxyPort;

    public java.net.Proxy proxyFor(String url) {
        if (proxyHost == null || proxyHost.isBlank()) return java.net.Proxy.NO_PROXY;
        if (proxyPort == null || proxyPort < 1 || proxyPort > 65535)
            throw new IllegalStateException("模型代理端口配置无效");
        String host = java.net.URI.create(url).getHost();
        if (host == null) throw new IllegalStateException("模型地址无效");
        if (host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]"))
            return java.net.Proxy.NO_PROXY;
        return new java.net.Proxy(java.net.Proxy.Type.HTTP, new java.net.InetSocketAddress(proxyHost, proxyPort));
    }

    public String chatUrl() {
        return trim(chatBaseUrl) + "/chat/completions";
    }

    public String embedUrl() {
        return trim(embedBaseUrl) + "/embeddings";
    }

    private String trim(String url) {
        if (url == null) return "";
        return url.trim().replaceAll("/+$", "");
    }
}
