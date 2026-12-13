package com.campus.qa.controller;
import com.campus.qa.auth.PublicAuthLimiter;
import com.campus.qa.auth.PublicEndpoint;
import com.campus.qa.common.*;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.rag.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
/**
 * 游客可见的只读问答通道：/api/public/** 在 AuthInterceptor 中整段放行。
 * 只有"看"开放——检索、生成、引用校验与登录问答同一套逻辑，但回答不落库、不产生会话，
 * 因此游客无法凭回答提交工单；工单、历史、资料管理、账号管理仍然必须登录。
 * POST 依旧要求 X-Requested-With 头（CSRF 防线由拦截器统一执行，未因开放游客而取消）。
 */
@RestController
@RequestMapping("/api/public/chat")
@PublicEndpoint
public class PublicChatController {
    private final AnswerService answers;
    private final KnowledgeService knowledge;
    private final PublicAuthLimiter limiter;
    private final Executor executor;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.campus.qa.service.LlmProviderService providerService;
    @Value("${app.guest.chat-enabled:true}") private boolean enabled;
    @Value("${app.guest.window-limit:20}") private int windowLimit;
    @Value("${app.guest.coverage-limit:60}") private int coverageLimit;
    public PublicChatController(AnswerService answers, KnowledgeService knowledge, PublicAuthLimiter limiter,
                                @Qualifier("chatExecutor") Executor executor) {
        this.answers = answers; this.knowledge = knowledge; this.limiter = limiter; this.executor = executor;
    }
    public record Question(
        @NotBlank(message="请输入问题") @Size(max=2000,message="问题不能超过2000字") String question,
        Long providerId,
        @Size(max=150,message="模型名称过长") String model
    ) {
        public Question(String question) { this(question, null, null); }
    }

    @GetMapping("/models")
    public Result<?> models(HttpServletRequest request) {
        requireGuestChat();
        limiter.check("guest-coverage", client(request), coverageLimit);
        return Result.ok(providerService == null ? Map.of("configured", false, "providers", List.of()) : providerService.availableModels());
    }

    @GetMapping("/knowledge-status")
    public Result<?> knowledgeStatus(HttpServletRequest request) {
        requireGuestChat();
        limiter.check("guest-coverage", client(request), coverageLimit);
        Map<String,Object> data = new LinkedHashMap<>(knowledge.coverage());
        data.put("guest", true);
        return Result.ok(data);
    }

    @PostMapping("/ask")
    public Result<?> ask(@Valid @RequestBody Question body, HttpServletRequest request) {
        requireGuestChat();
        limiter.check("guest-chat", client(request), windowLimit);
        return Result.ok(guestPayload(answers.askAnonymous(body.question(), body.providerId(), body.model(), null)));
    }

    @PostMapping(value="/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody Question body, HttpServletRequest request) {
        requireGuestChat();
        limiter.check("guest-chat", client(request), windowLimit);
        SseEmitter emitter = new SseEmitter(120000L);
        AtomicBoolean closed = new AtomicBoolean();
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> { closed.set(true); emitter.complete(); });
        emitter.onError(e -> closed.set(true));
        try { executor.execute(() -> {
            try {
                answers.askAnonymous(body.question(), body.providerId(), body.model(), new AnswerService.StreamCallback() {
                    public void onReferences(List<Retriever.ScoredChunk> refs) { send("references", AnswerPayload.references(refs)); }
                    public void onToken(String delta) { send("token", Map.of("delta",delta)); }
                    public void onDone(AnswerService.AnswerResult result) { send("done", guestPayload(result)); }
                    private void send(String event, Object data) {
                        if (closed.get()) throw new CancellationException("连接已关闭");
                        try { emitter.send(SseEmitter.event().name(event).data(data)); }
                        catch (Exception e) { closed.set(true); throw new CancellationException("连接已关闭"); }
                    }
                });
                emitter.complete();
            } catch (Exception e) {
                if (!closed.get()) {
                    try { emitter.send(SseEmitter.event().name("failure").data(Map.of("message",
                        e instanceof ApiException ? e.getMessage() : "问答处理失败，请登录后重试或提交工单"))); } catch (Exception ignored) {}
                    emitter.complete();
                }
            }
        }); } catch (RejectedExecutionException e) {
            throw new ApiException(503, "问答服务繁忙，请稍后重试");
        }
        return emitter;
    }

    private Map<String,Object> guestPayload(AnswerService.AnswerResult result) {
        Map<String,Object> data = new LinkedHashMap<>(AnswerPayload.of(result));
        data.put("guest", true);
        // 明确告诉前端：本次回答没有落库，messageId 为空，不能直接转工单。
        data.put("persisted", false);
        return data;
    }
    private void requireGuestChat() {
        if (!enabled) throw new ApiException(403, "游客问答未开放，请登录后使用");
    }
    /**
     * 限流按"直接对端"计数：对端是回环/内网（本机直连、Docker 内 Nginx 反代）时，
     * 取 X-Forwarded-For 最后一段作为真实客户端；最后一段由我们自己的代理追加，客户端无法伪造。
     */
    private static String client(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (peer == null) return "unknown";
        if (!trustedProxy(peer)) return peer;
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) return peer;
        String[] parts = forwarded.split(",");
        String last = parts[parts.length - 1].trim();
        return last.isEmpty() ? peer : last;
    }
    private static boolean trustedProxy(String address) {
        try {
            InetAddress ip = InetAddress.getByName(address);
            return ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress();
        } catch (Exception e) { return false; }
    }
}
