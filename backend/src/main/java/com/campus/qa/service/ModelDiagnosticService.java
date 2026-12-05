package com.campus.qa.service;
import com.campus.qa.config.LlmProperties;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.service.rag.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.sql.DataSource;
import java.net.URI;
import java.util.*;
@Service
@RequiredArgsConstructor
public class ModelDiagnosticService {
    private final LlmProperties config;
    private final EmbeddingService embedding;
    private final LlmClient chat;
    private final KnowledgeService knowledge;
    private final DataSource source;
    @Value("${app.demo:false}") private boolean demo;
    @Value("${app.embedding.local:${app.demo:false}}") private boolean localEmbedding;
    public Map<String,Object> status() {
        var docs = knowledge.listDocuments();
        long ready = docs.stream().filter(d -> KbDocument.READY.equals(d.getStatus()) && embedding.signature().equals(d.getEmbeddingSignature())).count();
        long stale = docs.stream().filter(d -> KbDocument.READY.equals(d.getStatus()) && !embedding.signature().equals(d.getEmbeddingSignature())).count();
        String database;
        try (var connection = source.getConnection()) { database = connection.getMetaData().getDatabaseProductName(); }
        catch (Exception e) { database = "不可用"; }
        return Map.of("demo",demo,"localEmbedding",localEmbedding,"database",database,"readyDocuments",ready,"staleDocuments",stale,
            "chat", Map.of("model",demo ? "资料原文摘录" : config.getChatModel(),"host",demo ? "本机" : URI.create(config.getChatBaseUrl().trim()).getHost()),
            "embedding",Map.of("model",localEmbedding ? "本地词汇哈希" : config.getEmbedModel(),"dimension",config.getEmbedDim(),
                "host",localEmbedding ? "本机" : URI.create(config.getEmbedBaseUrl().trim()).getHost()));
    }
    // Explicit admin action only. It never sends uploaded school documents.
    public Map<String,Object> check() {
        if (demo) return Map.of("demo",true,"message","当前为离线演示，无需连接云端模型","embeddingOk",true,"chatOk",true);
        Map<String,Object> result = new LinkedHashMap<>(); result.put("demo",false);
        long start = System.currentTimeMillis();
        try {
            float[] vector = embedding.embedBatch(List.of("校园服务连接检查")).get(0);
            result.put("embeddingOk",true); result.put("dimension",vector.length);
            result.put("embeddingMessage",localEmbedding ? "本地词汇索引可用，未调用外部向量接口" : "向量接口可用");
        } catch (Exception e) { result.put("embeddingOk",false); result.put("embeddingMessage",safeMessage(e)); }
        result.put("embeddingLatencyMs",System.currentTimeMillis()-start);
        start = System.currentTimeMillis();
        try {
            var response = chat.chatStream("你正在参与接口连接检查。请只回复：连接成功。","请确认连接。",null,32);
            if (response.content().isBlank()) throw new IllegalStateException("模型返回空内容");
            result.put("chatOk",true); result.put("chatMessage","对话接口可用");
        } catch (Exception e) { result.put("chatOk",false); result.put("chatMessage",safeMessage(e)); }
        result.put("chatLatencyMs",System.currentTimeMillis()-start);
        return result;
    }
    private String safeMessage(Exception e) {
        return e instanceof ModelServiceException ? e.getMessage() : "连接失败，请检查网络、模型名称、地域及服务端配置";
    }
}

