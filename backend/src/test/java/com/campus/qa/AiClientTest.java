package com.campus.qa;
import com.campus.qa.config.LlmProperties;
import com.campus.qa.service.rag.*;
import com.campus.qa.entity.KbChunk;
import cn.hutool.json.JSONUtil;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class AiClientTest {
    HttpServer server;
    LlmProperties config;
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        config = new LlmProperties();
        String base = "http://127.0.0.1:"+server.getAddress().getPort();
        config.setEmbedBaseUrl(base); config.setChatBaseUrl(base); config.setEmbedApiKey("test-key"); config.setChatApiKey("test-key");
        config.setEmbedModel("test-embedding"); config.setChatModel("test-chat"); config.setEmbedDim(3);
        server.start();
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }
    @Test void configuredProxyKeepsLoopbackModelCallsDirect() {
        config.setProxyHost("127.0.0.1");
        config.setProxyPort(7897);
        assertThat(config.proxyFor("https://example.com/v1").type()).isEqualTo(java.net.Proxy.Type.HTTP);
        assertThat(config.proxyFor(config.embedUrl())).isEqualTo(java.net.Proxy.NO_PROXY);
        config.setProxyPort(0);
        assertThatThrownBy(() -> config.proxyFor("https://example.com/v1"))
            .isInstanceOf(IllegalStateException.class);
    }
    @Test void ticketReferenceSnapshotKeepsNormalChunksAndBoundsLongUnicodeText() {
        var chunk = new KbChunk();
        chunk.setContent("前言".repeat(70) + "重要办理条件");
        var ref = new Retriever.ScoredChunk(chunk, 0.8, 0, 0.8, 1);
        var client = new LlmClient(config);
        String preview = JSONUtil.parseArray(client.buildReferencesJson(List.of(ref))).getJSONObject(0).getStr("preview");
        assertThat(preview).contains("重要办理条件");
        chunk.setContent("校".repeat(399) + "😀" + "后续内容");
        preview = JSONUtil.parseArray(client.buildReferencesJson(List.of(ref))).getJSONObject(0).getStr("preview");
        assertThat(preview).endsWith("😀…").doesNotContain("后续内容");
    }
    @Test void externalEmbeddingResponseIsReorderedAndValidated() {
        server.createContext("/embeddings", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = "{\"data\":[{\"index\":1,\"embedding\":[0,1,0]},{\"index\":0,\"embedding\":[1,0,0]}]}".getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(200,bytes.length); req.getResponseBody().write(bytes); req.close();
        });
        EmbeddingService service = new EmbeddingService(config);
        var vectors = service.embedBatch(List.of("first","second"));
        assertThat(vectors.get(0)).containsExactly(1,0,0);
        assertThat(vectors.get(1)).containsExactly(0,1,0);
    }
    @Test void malformedEmbeddingIsNotSilentlyAccepted() {
        server.createContext("/embeddings", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = "{\"data\":[{\"index\":0,\"embedding\":[1,0]}]}".getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(200,bytes.length); req.getResponseBody().write(bytes); req.close();
        });
        assertThatThrownBy(() -> new EmbeddingService(config).embed("test")).hasMessageContaining("维度");
    }
    @Test void invalidEmbeddingBatchSizeFailsBeforeMakingARequest() {
        for (int size : List.of(0, -1)) {
            config.setEmbedBatchSize(size);
            assertThatThrownBy(() -> new EmbeddingService(config).embedBatch(List.of("test")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("批量大小必须大于 0");
        }
    }
    @Test void externalChatStreamsIncrementalText() {
        server.createContext("/chat/completions", req -> {
            String request = new String(req.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            assertThat(request).contains("test-chat","stream");
            String events = "data: {\"choices\":[{\"delta\":{\"content\":\"校园\"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"服务\"}}],\"usage\":{\"total_tokens\":4}}\n\n" +
                "data: [DONE]\n\n";
            byte[] bytes = events.getBytes(StandardCharsets.UTF_8);
            req.getResponseHeaders().set("Content-Type","text/event-stream");
            req.sendResponseHeaders(200,bytes.length); req.getResponseBody().write(bytes); req.close();
        });
        List<String> deltas = new ArrayList<>();
        var result = new LlmClient(config).chatStream("system","question",deltas::add);
        assertThat(deltas).containsExactly("校园","服务");
        assertThat(result.content()).isEqualTo("校园服务");
        assertThat(result.tokenUsage()).isEqualTo(4);
    }
    @Test void interruptedModelStreamIsNotAcceptedAsCompleteAnswer() {
        server.createContext("/chat/completions", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = "data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n".getBytes(StandardCharsets.UTF_8);
            req.getResponseHeaders().set("Content-Type","text/event-stream");
            req.sendResponseHeaders(200,bytes.length); req.getResponseBody().write(bytes); req.close();
        });
        assertThatThrownBy(() -> new LlmClient(config).chatStream("system","question",null)).hasMessageContaining("中断");
    }
    @Test void cancelledConsumerDoesNotBecomeModelFailure() {
        server.createContext("/chat/completions", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = "data: {\"choices\":[{\"delta\":{\"content\":\"校园服务\"}}]}\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(200, bytes.length); req.getResponseBody().write(bytes); req.close();
        });
        assertThatThrownBy(() -> new LlmClient(config).chatStream("system", "question", text -> {
            throw new java.util.concurrent.CancellationException("用户已关闭连接");
        })).isInstanceOf(java.util.concurrent.CancellationException.class);
    }
    @Test void tokenLimitDoesNotTurnPartialOutputIntoSuccessfulAnswer() {
        serveChat("data: {\"choices\":[{\"delta\":{\"content\":\"尚未说完\"},\"finish_reason\":\"length\"}]}\n\ndata: [DONE]\n\n");
        assertThatThrownBy(() -> new LlmClient(config).chatStream("system", "question", null))
            .isInstanceOf(ModelServiceException.class).hasMessageContaining("输出长度上限");
    }
    @Test void filteredOrToolOutputIsNotAcceptedAsAPlainAnswer() {
        serveChat("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"content_filter\"}]}\n\ndata: [DONE]\n\n");
        assertThatThrownBy(() -> new LlmClient(config).chatStream("system", "question", null))
            .isInstanceOf(ModelServiceException.class).hasMessageContaining("未正常完成");
    }
    @Test void explicitStopIsAcceptedWithoutDoneMarker() {
        serveChat("data: {\"choices\":[{\"delta\":{\"content\":\"完整回答\"},\"finish_reason\":\"stop\"}]}\n\n");
        assertThat(new LlmClient(config).chatStream("system", "question", null).content()).isEqualTo("完整回答");
    }
    @Test void nullFinishReasonAllowsMoreTokens() {
        serveChat("data: {\"choices\":[{\"delta\":{\"content\":\"校园\"},\"finish_reason\":null}]}\n\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"服务\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n");
        assertThat(new LlmClient(config).chatStream("system", "question", null).content()).isEqualTo("校园服务");
    }
    private void serveChat(String events) {
        server.createContext("/chat/completions", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = events.getBytes(StandardCharsets.UTF_8);
            req.getResponseHeaders().set("Content-Type", "text/event-stream");
            req.sendResponseHeaders(200, bytes.length); req.getResponseBody().write(bytes); req.close();
        });
    }
    @Test void providerErrorsDoNotExposeResponseBodyOrCredentials() {
        server.createContext("/embeddings", req -> {
            req.getRequestBody().readAllBytes();
            byte[] bytes = "secret-body-with-test-key".getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(401,bytes.length);req.getResponseBody().write(bytes);req.close();
        });
        assertThatThrownBy(() -> new EmbeddingService(config).embed("test")).hasMessageContaining("401")
            .hasMessageNotContaining("secret-body").hasMessageNotContaining("test-key");
    }
    @Test void changingEmbeddingModelCannotReuseOldQueryCache() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/embeddings", req -> {
            calls.incrementAndGet();req.getRequestBody().readAllBytes();
            byte[] bytes = "{\"data\":[{\"index\":0,\"embedding\":[1,0,0]}]}".getBytes(StandardCharsets.UTF_8);
            req.sendResponseHeaders(200,bytes.length);req.getResponseBody().write(bytes);req.close();
        });
        var embeddings = new EmbeddingService(config);
        embeddings.embed("same-question");embeddings.embed("same-question");
        assertThat(calls.get()).isEqualTo(1);
        config.setEmbedModel("new-model");embeddings.embed("same-question");
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void deepSeekThinkingCanBeDisabledWithoutChangingOtherProviders() {
        config.setThinkingType("disabled");
        server.createContext("/chat/completions", req -> {
            String request = new String(req.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            assertThat(request).contains("\"thinking\":{\"type\":\"disabled\"}");
            byte[] bytes = "data: {\"choices\":[{\"delta\":{\"content\":\"OK\"}}]}\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8);
            req.getResponseHeaders().set("Content-Type","text/event-stream");
            req.sendResponseHeaders(200,bytes.length);req.getResponseBody().write(bytes);req.close();
        });
        assertThat(new LlmClient(config).chatStream("system","question",null).content()).isEqualTo("OK");
    }
}

