package com.campus.qa.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RAG 参数配置
 * 对应 application.yml 中的 app.rag.*
 *
 * 数据库中的切分和检索配置优先，配置文件提供缺省值。
 */
@Data
@ConfigurationProperties(prefix = "app.rag")
public class RagProperties {

    /** 切分策略 FIXED / PARAGRAPH / OVERLAP */
    private String splitStrategy = "OVERLAP";

    /** 切分长度（字符） */
    private Integer chunkSize = 400;

    /** 重叠长度（字符），仅 OVERLAP 策略使用 */
    private Integer chunkOverlap = 80;

    /** 最终返回条数 */
    private Integer topK = 5;

    /** 置信度阈值，低于则判定"知识库无此内容"并转人工 */
    private Double scoreThreshold = 0.35;

    /**
     * 检索引擎：
     * legacy（默认）：本仓库原有的手写 RAG 管线；
     * langchain4j：向量化与检索走 LangChain4j（EmbeddingModel / EmbeddingStore）。
     *
     * 两种引擎共用同一批向量与同一个模型签名，切换不需要重建索引。
     */
    private String engine = "legacy";

}
