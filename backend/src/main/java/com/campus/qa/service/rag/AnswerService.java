package com.campus.qa.service.rag;
import com.campus.qa.common.ApiException;
import com.campus.qa.config.*;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.ChatHistoryService;
import lombok.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnswerService {
    private final Retriever retriever;
    private final PromptBuilder prompts;
    private final LlmClient llm;
    private final KnowledgeService knowledge;
    private final ChatHistoryService history;

    /**
     * 核心数据守卫：字段注入是为了不改变既有的 5 参构造签名与既有单测。
     * 命中核心数据时把回答改为"转人工"，不返回任何核心资料内容。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.campus.qa.service.CoreDataGuard coreGuard;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.campus.qa.service.LlmProviderService providerService;
    @Value("${app.demo:false}") private boolean demo;
    @Data @Builder
    public static class AnswerResult {
        private Long messageId;
        private Long sessionId;
        private String answer;
        private boolean fallback;
        private boolean demo;
        private String fallbackReason;
        private boolean modelInvoked;
        private String usedModel;
        private String usedProviderName;
        private double topScore;
        private int latencyMs;
        private List<Retriever.ScoredChunk> references;
        private List<Retriever.ScoredChunk> recommendations;
    }
    public interface StreamCallback {
        void onReferences(List<Retriever.ScoredChunk> refs);
        void onToken(String delta);
        void onDone(AnswerResult result);
    }
    /** 游客问答：不落库、不产生会话，其余检索、生成与引用校验与登录问答完全一致。 */
    public AnswerResult askAnonymous(String question, StreamCallback callback) { return ask(null, question, null, null, callback); }
    public AnswerResult askAnonymous(String question, Long providerId, String model, StreamCallback callback) { return ask(null, question, providerId, model, callback); }
    /** userId 为 null 时按游客处理：回答不写入 chat_session / chat_message。 */
    public AnswerResult ask(Long userId, String question, StreamCallback callback) { return ask(userId, question, null, null, callback); }
    public AnswerResult ask(Long userId, String question, Long providerId, String model, StreamCallback callback) {
        if (question == null || question.isBlank() || question.length() > 2000) throw new IllegalArgumentException("问题需为1至2000字");
        question = question.trim();
        long start = System.currentTimeMillis();
        Long kbId = knowledge.getDefaultKbId();
        var kb = knowledge.getById(kbId);
        int topK = kb == null || kb.getTopK() == null || kb.getTopK() < 1 ? 3 : kb.getTopK();
        List<Retriever.ScoredChunk> refs;
        // 核心数据在检索前拦截：一旦问题落在核心资料范围内，直接转工单，不检索、不调用模型。
        // 放在检索之后判断是不够的——无关资料偶尔会越过阈值，模型会拿它拼出一个看似正常的答案。
        var coreHit = coreGuard == null ? java.util.Optional.<String>empty() : coreGuard.match(kbId, question);
        // 数据分级：游客只能看到公开资料，登录用户额外可见办公信息；核心数据任何角色都不检索。
        var visibilities = com.campus.qa.entity.DataLevel.retrievableFor(userId == null);
        if (coreHit.isPresent()) {
            refs = List.of();
        } else {
            try { refs = retriever.search(kbId, question, "HYBRID", topK, visibilities); }
            catch (Exception e) { log.warn("检索失败", e); throw new ApiException(503, "资料检索暂时不可用，请稍后重试或直接提交咨询工单"); }
        }
        double threshold = kb == null || kb.getScoreThreshold() == null ? 0.35 : kb.getScoreThreshold().doubleValue();
        double score = refs.isEmpty() ? 0 : refs.get(0).getFinalScore();
        boolean fallback = refs.isEmpty() || score < threshold;
        refs = refs.stream().filter(r -> r.getFinalScore() >= threshold).toList();
        // Do not display weak matches as supporting evidence.
        if (fallback) refs = List.of();
        // 推荐仅表示检索相关，独立于最终引用校验；低于阈值的资料不推荐。
        List<Retriever.ScoredChunk> recommendations = refs.stream()
            .filter(r -> r.getChunk().getDocId() != null)
            .collect(java.util.stream.Collectors.collectingAndThen(
                java.util.stream.Collectors.toMap(r -> r.getChunk().getDocId(), r -> r, (first, ignored) -> first, java.util.LinkedHashMap::new),
                map -> List.copyOf(map.values())));
        if (callback != null) callback.onReferences(refs);
        String answer;
        String fallbackReason = null;
        boolean modelInvoked = false;
        String usedModel = null;
        String usedProviderName = null;
        int tokenUsage = 0;
        boolean hasDynamicProvider = providerId != null || (providerService != null && providerService.hasActiveProvider());
        boolean effectiveDemo = demo && !hasDynamicProvider;
        if (fallback) {
            if (coreHit.isPresent()) {
                fallbackReason = "CORE_DATA";
                answer = "该问题涉及核心数据（「" + coreHit.get() + "」），按数据分级规则不对外公开，问答不会基于此类资料作答。"
                    + "请提交工单，由管理员在权限范围内核实后回复你。";
            } else {
                fallbackReason = "NO_MATCH";
                answer = "当前知识库没有检索到能支持回答的资料，无法确认这个问题。你可以补充问题描述，或提交工单请管理员核实。";
            }
        } else if (effectiveDemo) {
            answer = "【离线演示 · 资料原文摘录】\n" + refs.get(0).getContent() +
                "\n[来源: 1]\n\n当前未调用大模型；演示资料不代表学校正式规定。";
            if (callback != null) callback.onToken(answer);
        } else {
            try {
                if (providerService != null) {
                    var targetOpt = providerService.resolveTarget(providerId, model);
                    if (targetOpt.isPresent()) {
                        usedModel = targetOpt.get().model();
                        usedProviderName = targetOpt.get().providerName();
                    }
                }
                modelInvoked = true;
                boolean explicitSelection = providerId != null || (model != null && !model.isBlank());
                var completion = explicitSelection
                    ? llm.chatStream(prompts.buildSystemPrompt(), prompts.buildUserPrompt(question, refs),
                        callback == null ? null : callback::onToken, providerId, model)
                    : llm.chatStream(prompts.buildSystemPrompt(), prompts.buildUserPrompt(question, refs),
                        callback == null ? null : callback::onToken);
                answer = completion.content();
                tokenUsage = completion.tokenUsage();
                if (answer == null || answer.isBlank()) throw new IllegalStateException("模型返回空内容");
                fallback = prompts.isNoAnswer(answer);
                if (fallback) {
                    fallbackReason = "INSUFFICIENT_CONTENT";
                    answer = "检索到了相关资料，但内容不足以确认这个问题的答案。为避免编造信息，请提交工单由管理员核实。";
                } else if (!AnswerCitationValidator.valid(answer, refs.size())) {
                    fallback = true;
                    fallbackReason = "INVALID_CITATION";
                    answer = "模型返回的引用缺失或编号无效，本次回答未通过引用校验。请重试或提交工单，由管理员结合原文核实。";
                }
            } catch (Exception e) {
                if (e instanceof java.util.concurrent.CancellationException cancelled) throw cancelled;
                log.warn("生成失败", e);
                answer = "回答生成服务暂时不可用。请稍后重试，或提交咨询工单由管理员处理。";
                fallback = true;
                fallbackReason = "MODEL_UNAVAILABLE";
            }
        }
        if (fallback) {
            refs = List.of();
        } else {
            var selected = AnswerCitationValidator.select(answer, refs);
            answer = selected.answer();
            refs = selected.references();
        }
        if (!fallback && !effectiveDemo && refs.stream().anyMatch(r -> r.getDocName() != null && r.getDocName().startsWith("【毕设演示】")))
            answer = "【毕设演示·含虚构资料，不代表真实学校】\n" + answer;
        int latency = (int) (System.currentTimeMillis() - start);
        Long messageId = null, sessionId = null;
        if (userId != null) {
            // 只有已登录用户才写历史；游客回答不产生无主会话与消息记录。
            var saved = history.save(userId, kbId, question, answer, llm.buildReferencesJson(refs), score, latency, tokenUsage);
            messageId = saved.messageId(); sessionId = saved.sessionId();
        }
        AnswerResult result = AnswerResult.builder().messageId(messageId).sessionId(sessionId)
            .answer(answer).fallback(fallback).fallbackReason(fallbackReason).modelInvoked(modelInvoked)
            .usedModel(usedModel).usedProviderName(usedProviderName)
            .demo(effectiveDemo).topScore(score).latencyMs(latency).references(refs).recommendations(recommendations).build();
        if (callback != null) callback.onDone(result);
        return result;
    }
}

