package com.campus.qa;

import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.entity.LlmProvider;
import com.campus.qa.mapper.KbDocumentMapper;
import com.campus.qa.mapper.LlmProviderMapper;
import com.campus.qa.service.ApiKeyCryptoService;
import com.campus.qa.service.LlmProviderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:provider-flow-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "app.demo=true",
        "app.upload-dir=./target/provider-flow-uploads",
        "jwt.secret=provider-flow-test-secret-is-at-least-thirty-two-bytes-long"
})
@AutoConfigureMockMvc
class LlmProviderFlowTest {

    static HttpServer stubServer;
    static final AtomicReference<String> lastAuthHeader = new AtomicReference<>("");
    static final AtomicReference<String> lastChatBody = new AtomicReference<>("");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired LlmProviderMapper providerMapper;
    @Autowired KbDocumentMapper documentMapper;
    @Autowired ApiKeyCryptoService crypto;

    @BeforeAll
    static void startStubServer() throws Exception {
        stubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stubServer.createContext("/v1/models", exchange -> {
            lastAuthHeader.set(Optional.ofNullable(exchange.getRequestHeaders().getFirst("Authorization")).orElse(""));
            byte[] bytes = "{\"data\":[{\"id\":\"z-model\"},{\"id\":\"a-model\"},{\"id\":\"m-model\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        stubServer.createContext("/no-models", exchange -> {
            byte[] bytes = "{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        stubServer.createContext("/v1/chat/completions", exchange -> {
            lastAuthHeader.set(Optional.ofNullable(exchange.getRequestHeaders().getFirst("Authorization")).orElse(""));
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastChatBody.set(reqBody);
            boolean isStream = reqBody.contains("\"stream\":true");
            if (isStream) {
                String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"请前往图书馆三楼办理借阅手续。[来源: 1]\"}}]}\n\n"
                        + "data: [DONE]\n\n";
                byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } else {
                byte[] bytes = "{\"id\":\"cmpl-1\",\"model\":\"deepseek-chat\",\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        stubServer.start();
    }

    @AfterAll
    static void stopStubServer() {
        if (stubServer != null) stubServer.stop(0);
    }

    private String stubBaseUrl() {
        return "http://127.0.0.1:" + stubServer.getAddress().getPort();
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .header("X-Requested-With", "CampusQA")
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        String cookie = result.getResponse().getHeader("Set-Cookie").split(";")[0];
        return new Cookie(AuthService.COOKIE, cookie.substring(AuthService.COOKIE.length() + 1));
    }

    @Test
    void cryptoEncryptsDecryptsAndMasksCorrectly() {
        String raw = "sk-a1b299998888c3d4";
        String enc1 = crypto.encrypt(raw);
        String enc2 = crypto.encrypt(raw);
        assertThat(enc1).startsWith("v1:").doesNotContain(raw);
        assertThat(enc1).isNotEqualTo(enc2); // random GCM IV
        assertThat(crypto.decrypt(enc1)).isEqualTo(raw);
        assertThat(crypto.mask(raw)).isEqualTo("sk-a1b2****c3d4");
        assertThat(LlmProviderService.resolveCompletionsUrl("https://api.deepseek.com/v1", "/v1/chat/completions"))
                .isEqualTo("https://api.deepseek.com/v1/chat/completions");
        assertThat(LlmProviderService.resolveCompletionsUrl("https://api.deepseek.com", "/v1/chat/completions"))
                .isEqualTo("https://api.deepseek.com/v1/chat/completions");
    }

    @Test
    void fullProviderLifecycleFetchTestAndDynamicChatLinkage() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        Cookie student = login("student", "Student@123456");

        // 1. 初始化严禁自动插入占位厂商记录
        assertThat(providerMapper.selectCount(null)).isZero();

        // 2. 权限隔离：学生不可访问管理接口，但可访问 available 模型列表
        mvc.perform(get("/api/providers/presets").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/providers").cookie(student)).andExpect(status().isForbidden());

        // 3. 15 家预置厂商元数据
        JsonNode presets = json.readTree(
                mvc.perform(get("/api/providers/presets").cookie(admin))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(presets.size()).isEqualTo(15);

        // 4. 自动拉取 /models（支持 + 不支持兜底）
        JsonNode fetched = json.readTree(
                mvc.perform(post("/api/providers/fetch-models")
                                .cookie(admin)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content(json.writeValueAsString(Map.of(
                                        "baseUrl", stubBaseUrl(),
                                        "apiKey", "sk-a1b299998888c3d4"
                                ))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(fetched.get("supported").asBoolean()).isTrue();
        assertThat(fetched.get("models").get(0).asText()).isEqualTo("a-model");
        assertThat(fetched.get("models").get(1).asText()).isEqualTo("m-model");
        assertThat(fetched.get("models").get(2).asText()).isEqualTo("z-model");

        JsonNode unsupported = json.readTree(
                mvc.perform(post("/api/providers/fetch-models")
                                .cookie(admin)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content(json.writeValueAsString(Map.of(
                                        "baseUrl", stubBaseUrl() + "/no-models",
                                        "apiKey", ""
                                ))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(unsupported.get("supported").asBoolean()).isFalse();
        assertThat(unsupported.get("message").asText()).contains("手动");

        // 5. 创建供应商（带密钥）：AES-256-GCM 落库、返回脱敏掩码、绝不下发明文
        String secretKey = "sk-a1b277776666c3d4";
        String createResp = mvc.perform(post("/api/providers")
                        .cookie(admin)
                        .header("X-Requested-With", "CampusQA")
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "name", "DeepSeek 测试",
                                "providerType", "deepseek",
                                "baseUrl", stubBaseUrl(),
                                "completionsPath", "/v1/chat/completions",
                                "apiKey", secretKey,
                                "models", List.of("deepseek-chat", "deepseek-reasoner"),
                                "defaultModel", "deepseek-chat",
                                "isDefault", true,
                                "enabled", true
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(createResp).doesNotContain(secretKey).contains("sk-a1b2****c3d4");
        long providerId = json.readTree(createResp).get("data").get("id").asLong();

        LlmProvider dbRow = providerMapper.selectById(providerId);
        assertThat(dbRow.getApiKeyEncrypted()).startsWith("v1:").doesNotContain(secretKey);
        assertThat(crypto.decrypt(dbRow.getApiKeyEncrypted())).isEqualTo(secretKey);

        // 6. 编辑时 API Key 留空保持原密钥不变
        String updateResp = mvc.perform(put("/api/providers/" + providerId)
                        .cookie(admin)
                        .header("X-Requested-With", "CampusQA")
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "name", "DeepSeek 官方",
                                "apiKey", "",
                                "defaultModel", "deepseek-reasoner"
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(updateResp).contains("sk-a1b2****c3d4").contains("deepseek-reasoner").doesNotContain(secretKey);
        assertThat(crypto.decrypt(providerMapper.selectById(providerId).getApiKeyEncrypted())).isEqualTo(secretKey);

        // 7. 添加无密钥本地 Ollama 供应商
        JsonNode ollamaResp = json.readTree(
                mvc.perform(post("/api/providers")
                                .cookie(admin)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content(json.writeValueAsString(Map.of(
                                        "name", "本地 Ollama",
                                        "providerType", "ollama",
                                        "baseUrl", stubBaseUrl(),
                                        "completionsPath", "/v1/chat/completions",
                                        "apiKey", "",
                                        "models", List.of("qwen2.5:7b"),
                                        "defaultModel", "qwen2.5:7b",
                                        "enabled", true
                                ))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        long ollamaId = ollamaResp.get("id").asLong();
        assertThat(ollamaResp.get("hasApiKey").asBoolean()).isFalse();

        // 8. 测试连通性（真实请求 + 返回模型名与耗时 ms）
        JsonNode testRes = json.readTree(
                mvc.perform(post("/api/providers/" + providerId + "/test")
                                .cookie(admin)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content("{}"))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(testRes.get("ok").asBoolean()).isTrue();
        assertThat(testRes.get("latencyMs").asLong()).isGreaterThanOrEqualTo(1L);
        assertThat(lastAuthHeader.get()).isEqualTo("Bearer " + secretKey);
        assertThat(lastChatBody.get()).contains("\"max_tokens\":1");

        // 9. 无密钥 Ollama 也可探活且不发送 Authorization
        JsonNode ollamaTest = json.readTree(
                mvc.perform(post("/api/providers/" + ollamaId + "/test")
                                .cookie(admin)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content("{}"))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(ollamaTest.get("ok").asBoolean()).isTrue();
        assertThat(lastAuthHeader.get()).isEmpty();

        // 10. 全局联动：available & public/chat/models 动态返回且不泄露任何密钥/掩码
        String availableBody = mvc.perform(get("/api/providers/available").cookie(student))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(availableBody)
                .contains("\"configured\":true")
                .contains("deepseek-reasoner")
                .contains("qwen2.5:7b")
                .doesNotContain(secretKey)
                .doesNotContain("sk-a1b2****c3d4");

        String publicBody = mvc.perform(get("/api/public/chat/models"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(publicBody).contains("\"configured\":true").contains("deepseek-reasoner");

        // 11. 真实对话联动：未指定模型时自动跟随默认供应商模型；指定模型时按所选模型路由
        MvcResult upload = mvc.perform(multipart("/api/kb/upload")
                        .file(new MockMultipartFile("file", "lib-guide.txt", "text/plain",
                                "校园图书馆借阅手续统一在图书馆三楼服务台办理。".getBytes(StandardCharsets.UTF_8)))
                        .cookie(admin)
                        .header("X-Requested-With", "CampusQA"))
                .andExpect(status().isOk())
                .andReturn();
        long docId = json.readTree(upload.getResponse().getContentAsString()).get("data").get("id").asLong();
        awaitReady(docId);

        JsonNode defaultChat = json.readTree(
                mvc.perform(post("/api/chat/ask")
                                .cookie(student)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content(json.writeValueAsString(Map.of("question", "图书馆借阅手续在哪里办理？"))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(defaultChat.get("demo").asBoolean()).isFalse();
        assertThat(defaultChat.get("usedModel").asText()).isEqualTo("deepseek-reasoner");
        assertThat(lastChatBody.get()).contains("\"model\":\"deepseek-reasoner\"");

        JsonNode explicitChat = json.readTree(
                mvc.perform(post("/api/chat/ask")
                                .cookie(student)
                                .header("X-Requested-With", "CampusQA")
                                .contentType("application/json")
                                .content(json.writeValueAsString(Map.of(
                                        "question", "图书馆借阅手续在哪里办理？",
                                        "providerId", ollamaId,
                                        "model", "qwen2.5:7b"
                                ))))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
        ).get("data");
        assertThat(explicitChat.get("usedModel").asText()).isEqualTo("qwen2.5:7b");
        assertThat(lastChatBody.get()).contains("\"model\":\"qwen2.5:7b\"");
        assertThat(lastAuthHeader.get()).isEmpty();

        // 12. 删除默认供应商后，自动顺延下一个启用供应商为默认
        mvc.perform(delete("/api/providers/" + providerId)
                        .cookie(admin)
                        .header("X-Requested-With", "CampusQA"))
                .andExpect(status().isOk());
        assertThat(providerMapper.selectById(ollamaId).getIsDefault()).isEqualTo(1);

        mvc.perform(delete("/api/providers/" + ollamaId)
                        .cookie(admin)
                        .header("X-Requested-With", "CampusQA"))
                .andExpect(status().isOk());
        assertThat(providerMapper.selectCount(null)).isZero();
    }

    private void awaitReady(long docId) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            KbDocument doc = documentMapper.selectById(docId);
            if (KbDocument.READY.equals(doc.getStatus())) return;
            if (KbDocument.FAILED.equals(doc.getStatus())) throw new AssertionError(doc.getErrorMsg());
            Thread.sleep(50);
        }
        throw new AssertionError("文档入库超时");
    }
}
