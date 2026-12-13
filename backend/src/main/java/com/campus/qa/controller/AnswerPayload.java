package com.campus.qa.controller;
import com.campus.qa.service.rag.AnswerService;
import com.campus.qa.service.rag.Retriever;
import java.util.*;
/** 问答响应体构造：登录问答与游客问答共用同一份字段约定，避免两处字段漂移。 */
final class AnswerPayload {
    private AnswerPayload() {}
    static Map<String,Object> of(AnswerService.AnswerResult r) {
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("messageId",r.getMessageId()); data.put("sessionId",r.getSessionId()); data.put("answer",r.getAnswer());
        data.put("fallback",r.isFallback()); data.put("demo",r.isDemo()); data.put("latencyMs",r.getLatencyMs());
        data.put("fallbackReason",r.getFallbackReason()); data.put("modelInvoked",r.isModelInvoked());
        if (r.getUsedModel() != null) data.put("usedModel", r.getUsedModel());
        if (r.getUsedProviderName() != null) data.put("usedProviderName", r.getUsedProviderName());
        data.put("references",references(r.getReferences()));
        data.put("recommendations",references(r.getRecommendations() == null ? List.of() : r.getRecommendations()));
        return data;
    }
    static List<Map<String,Object>> references(List<Retriever.ScoredChunk> refs) {
        return refs.stream().map(r -> {
            Map<String,Object> item = new LinkedHashMap<>(); item.put("chunkId",r.getChunkId()); item.put("docName",r.getDocName());
            item.put("page",r.getPageNo()); item.put("preview",r.getContent()); return item;
        }).toList();
    }
}
