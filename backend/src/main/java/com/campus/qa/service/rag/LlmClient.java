package com.campus.qa.service.rag;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.campus.qa.config.LlmProperties;
import com.campus.qa.service.LlmProviderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * 大模型调用服务
 *
 * 支持 OpenAI 兼容的 /chat/completions 接口，并实现 SSE 流式输出：
 * 每收到一个 token 就通过回调推送给前端，实现"打字机效果"。
 *
 * 兼容的服务商：
 *  - 通义千问：https://dashscope.aliyuncs.com/compatible-mode/v1
 *  - DeepSeek ：https://api.deepseek.com/v1
 *  - 本地 Ollama：http://localhost:11434/v1   ← 断网答辩时的兜底方案
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmClient {

    private final LlmProperties llm;

    /** 动态多模型供应商服务（字段注入以保持既有 1 参构造与单测兼容） */
    @Autowired(required = false)
    private LlmProviderService providerService;

    /** 生成结果统计 */
    public record ChatResult(String content, int tokenUsage, long latencyMs) {}

    private record Endpoint(String url, String apiKey, String model) {}

    private Endpoint resolveEndpoint(Long providerId, String modelOverride) {
        if (providerService != null) {
            var dynamic = providerService.resolveTarget(providerId, modelOverride);
            if (dynamic.isPresent()) {
                var target = dynamic.get();
                return new Endpoint(target.completionsUrl(), target.apiKey(), target.model());
            }
        }
        String fallbackUrl = llm.chatUrl();
        String fallbackModel = StrUtil.isNotBlank(modelOverride) ? modelOverride.trim() : llm.getChatModel();
        if (StrUtil.isBlank(llm.getChatBaseUrl()) || StrUtil.isBlank(fallbackModel)) {
            throw new ModelServiceException("尚未配置可用的对话模型供应商，请先前往管理端「模型供应商」添加配置");
        }
        String fallbackKey = llm.getChatApiKey() == null ? "" : llm.getChatApiKey().trim();
        if (StrUtil.isBlank(fallbackKey) && !LlmProviderService.isLocalUrl(llm.getChatBaseUrl())) {
            throw new IllegalStateException("请配置 LLM_API_KEY 或在管理端「模型供应商」添加配置");
        }
        return new Endpoint(fallbackUrl, fallbackKey, fallbackModel);
    }

    /**
     * 流式对话
     *
     * @param systemPrompt 系统提示词
     * @param userPrompt   用户提示词
     * @param onToken      每收到一个增量 token 时的回调（推送给前端）
     * @return 完整回答 + token 消耗 + 耗时
     */
    public ChatResult chatStream(String systemPrompt, String userPrompt, Consumer<String> onToken) {
        return chatStream(systemPrompt, userPrompt, onToken, llm.getMaxTokens(), null, null);
    }

    public ChatResult chatStream(String systemPrompt, String userPrompt, Consumer<String> onToken, int maxTokens) {
        return chatStream(systemPrompt, userPrompt, onToken, maxTokens, null, null);
    }

    public ChatResult chatStream(String systemPrompt, String userPrompt, Consumer<String> onToken,
                                 Long providerId, String modelOverride) {
        return chatStream(systemPrompt, userPrompt, onToken, llm.getMaxTokens(), providerId, modelOverride);
    }

    public ChatResult chatStream(String systemPrompt, String userPrompt, Consumer<String> onToken,
                                 int maxTokens, Long providerId, String modelOverride) {
        Endpoint endpoint = resolveEndpoint(providerId, modelOverride);
        long start = System.currentTimeMillis();

        JSONObject body = new JSONObject()
                .set("model", endpoint.model())
                .set("stream", true)
                .set("temperature", llm.getTemperature())
                .set("max_tokens", maxTokens)
                .set("messages", new JSONArray()
                        .set(new JSONObject().set("role", "system").set("content", systemPrompt))
                        .set(new JSONObject().set("role", "user").set("content", userPrompt)));
        if (StrUtil.isNotBlank(llm.getThinkingType()))
            body.set("thinking", new JSONObject().set("type", llm.getThinkingType()));
        // 流式模式下服务商默认不回 usage，必须显式要求，否则 token 统计恒为 0
        body.set("stream_options", new JSONObject().set("include_usage", true));

        StringBuilder full = new StringBuilder();
        int[] tokenUsage = {0};

        HttpRequest req = HttpRequest.post(endpoint.url())
                .setProxy(llm.proxyFor(endpoint.url()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .body(body.toString())
                .timeout(llm.getTimeoutMs());
        if (StrUtil.isNotBlank(endpoint.apiKey())) {
            req.header("Authorization", "Bearer " + endpoint.apiKey());
        }

        try (HttpResponse response = req.executeAsync()) {

            if (!response.isOk()) {
                throw ModelServiceException.http("对话", response.getStatus());
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.bodyStream(), StandardCharsets.UTF_8))) {

                String line;
                boolean completed = false;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank() || !line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) {
                        completed = true;
                        break;
                    }
                    JSONObject event = JSONUtil.parseObj(data);
                    if (event.get("error") != null) throw new IllegalStateException("模型服务返回错误");
                    JSONArray eventChoices = event.getJSONArray("choices");
                    if (eventChoices != null && !eventChoices.isEmpty()) {
                        String finish = eventChoices.getJSONObject(0).getStr("finish_reason");
                        if (StrUtil.isNotBlank(finish)) {
                            if ("length".equals(finish)) throw new ModelServiceException("模型回答达到输出长度上限，未生成完整答案，请缩短问题或调整输出上限");
                            if (!"stop".equals(finish)) throw new ModelServiceException("模型未正常完成回答，请调整问题后重试");
                            completed = true;
                        }
                    }
                    String delta = parseDelta(data, tokenUsage);
                    if (StrUtil.isNotEmpty(delta)) {
                        full.append(delta);
                        if (onToken != null) {
                            onToken.accept(delta);
                        }
                    }
                }
                if (!completed) throw new IllegalStateException("模型输出中断，请稍后重试");
            }
        } catch (Exception e) {
            if (e instanceof java.util.concurrent.CancellationException cancelled) throw cancelled;
            if (e instanceof ModelServiceException mse) throw mse;
            throw new ModelServiceException("对话接口连接或输出中断，请检查网络和模型配置");
        }

        long latency = System.currentTimeMillis() - start;
        return new ChatResult(full.toString(), tokenUsage[0], latency);
    }

    /**
     * 非流式对话（用于简单场景，如工单自动分类）
     */
    public String chat(String systemPrompt, String userPrompt) {
        Endpoint endpoint = resolveEndpoint(null, null);
        JSONObject body = new JSONObject()
                .set("model", endpoint.model())
                .set("stream", false)
                .set("temperature", llm.getTemperature())
                .set("max_tokens", llm.getMaxTokens())
                .set("messages", new JSONArray()
                        .set(new JSONObject().set("role", "system").set("content", systemPrompt))
                        .set(new JSONObject().set("role", "user").set("content", userPrompt)));
        if (StrUtil.isNotBlank(llm.getThinkingType()))
            body.set("thinking", new JSONObject().set("type", llm.getThinkingType()));

        HttpRequest req = HttpRequest.post(endpoint.url())
                .setProxy(llm.proxyFor(endpoint.url()))
                .header("Content-Type", "application/json")
                .body(body.toString())
                .timeout(llm.getTimeoutMs());
        if (StrUtil.isNotBlank(endpoint.apiKey())) {
            req.header("Authorization", "Bearer " + endpoint.apiKey());
        }

        try (HttpResponse response = req.execute()) {

            if (!response.isOk()) {
                throw ModelServiceException.http("对话", response.getStatus());
            }
            JSONObject json = JSONUtil.parseObj(response.body());
            return json.getJSONArray("choices")
                       .getJSONObject(0)
                       .getJSONObject("message")
                       .getStr("content");
        }
    }

    /**
     * 解析一行 SSE data，提取增量文本
     * 格式：{"choices":[{"delta":{"content":"你"},"index":0}],"usage":null}
     */
    private String parseDelta(String data, int[] tokenUsage) {
        try {
            JSONObject json = JSONUtil.parseObj(data);

            // 有些服务商在最后一个 chunk 里返回 usage
            JSONObject usage = json.getJSONObject("usage");
            if (usage != null && usage.getInt("total_tokens", 0) > 0) {
                tokenUsage[0] = usage.getInt("total_tokens");
            }

            JSONArray choices = json.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                return "";
            }
            JSONObject delta = choices.getJSONObject(0).getJSONObject("delta");
            if (delta == null) {
                return "";
            }
            return delta.getStr("content", "");
        } catch (Exception e) {
            log.debug("解析 SSE 分片失败（忽略）: {}", StrUtil.maxLength(data, 100));
            return "";
        }
    }

    /**
     * 组装引用出处 JSON（存 chat_message.references_json）
     */
    public String buildReferencesJson(List<Retriever.ScoredChunk> refs) {
        JSONArray arr = new JSONArray();
        for (Retriever.ScoredChunk ref : refs) {
            JSONObject o = new JSONObject()
                    .set("chunkId", ref.getChunkId())
                    .set("docName", ref.getDocName())
                    .set("page", ref.getPageNo())
                    .set("score", Math.round(ref.getFinalScore() * 1000) / 1000.0)
                    .set("preview", referencePreview(ref.getContent()));
            arr.add(o);
        }
        return arr.toString();
    }

    // Preserve the usual 400-character chunk in ticket snapshots while bounding
    // stored context for larger chunks; do not split a Unicode surrogate pair.
    private String referencePreview(String content) {
        if (content == null) return "";
        int limit = 400;
        if (content.codePointCount(0, content.length()) <= limit) return content;
        return content.substring(0, content.offsetByCodePoints(0, limit)) + "…";
    }
}
