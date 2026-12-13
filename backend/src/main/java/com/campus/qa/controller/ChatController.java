package com.campus.qa.controller;
import com.campus.qa.auth.CurrentUser;
import com.campus.qa.common.*;
import com.campus.qa.service.rag.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final AnswerService answers;
    private final Executor executor;
    @org.springframework.beans.factory.annotation.Autowired private com.campus.qa.service.KnowledgeService knowledge;
    public ChatController(AnswerService answers, @Qualifier("chatExecutor") Executor executor) {
        this.answers = answers; this.executor = executor;
    }
    public record Question(
        @NotBlank(message="请输入问题") @Size(max=2000,message="问题不能超过2000字") String question,
        Long providerId,
        @Size(max=150,message="模型名称过长") String model
    ) {
        public Question(String question) { this(question, null, null); }
    }
    @GetMapping("/knowledge-status") public Result<?> knowledgeStatus() { return Result.ok(knowledge.coverage()); }
    @PostMapping(value="/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody Question body, HttpServletRequest request) {
        Long userId = CurrentUser.get(request).getId();
        SseEmitter emitter = new SseEmitter(120000L);
        AtomicBoolean closed = new AtomicBoolean();
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> { closed.set(true); emitter.complete(); });
        emitter.onError(e -> closed.set(true));
        try { executor.execute(() -> {
            try {
                answers.ask(userId, body.question(), body.providerId(), body.model(), new AnswerService.StreamCallback() {
                    public void onReferences(List<Retriever.ScoredChunk> refs) { send("references", AnswerPayload.references(refs)); }
                    public void onToken(String delta) { send("token", Map.of("delta",delta)); }
                    public void onDone(AnswerService.AnswerResult result) { send("done", AnswerPayload.of(result)); }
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
                        e instanceof ApiException ? e.getMessage() : "问答处理失败，请重试或提交工单"))); } catch (Exception ignored) {}
                    emitter.complete();
                }
            }
        }); } catch (RejectedExecutionException e) {
            throw new ApiException(503, "问答服务繁忙，请稍后重试");
        }
        return emitter;
    }
    @PostMapping("/ask") public Result<?> ask(@Valid @RequestBody Question body, HttpServletRequest request) {
        return Result.ok(AnswerPayload.of(answers.ask(CurrentUser.get(request).getId(), body.question(), body.providerId(), body.model(), null)));
    }
}

