package com.campus.qa;
import com.campus.qa.auth.AuthService;
import com.campus.qa.mapper.KbDocumentMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:mixed-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/mixed-test-uploads",
    "jwt.secret=mixed-test-secret-is-at-least-thirty-two-bytes",
    "ADMIN_PASSWORD=MixedAdmin@123456","STUDENT_PASSWORD=MixedStudent@123456",
    "app.llm.chat-api-key=local-test-key","app.llm.embed-api-key=",
    "app.llm.chat-model=test-chat","app.llm.thinking-type=disabled",
    // 本用例验证"云端对话 + 本地向量"的混合模式：deepseek-test 档已切到真向量，这里显式回到本地向量
    "app.embedding.local=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("deepseek-test")
class MixedRetrievalFlowTest {
    static final AtomicInteger embedCalls = new AtomicInteger();
    static final HttpServer provider = start();
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbDocumentMapper docs;
    @DynamicPropertySource static void url(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:"+provider.getAddress().getPort();
        registry.add("app.llm.chat-base-url",()->base); registry.add("app.llm.embed-base-url",()->base);
    }
    static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/embeddings",r->{embedCalls.incrementAndGet();r.sendResponseHeaders(500,-1);r.close();});
            server.createContext("/chat/completions",r->{
                String request = new String(r.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                assertThat(request).contains("disabled","星河阅览室");
                byte[] bytes="data: {\"choices\":[{\"delta\":{\"content\":\"开放时间为09:00至17:00。[来源: 1]\"}}]}\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8);
                r.getResponseHeaders().set("Content-Type","text/event-stream");r.sendResponseHeaders(200,bytes.length);
                r.getResponseBody().write(bytes);r.close();
            });
            server.start();return server;
        } catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll static void stop() { provider.stop(0); }
    Cookie login(String user,String password) throws Exception {
        var result=mvc.perform(post("/api/auth/login").header("X-Requested-With","CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username",user,"password",password)))).andExpect(status().isOk()).andReturn();
        String cookie=result.getResponse().getHeader("Set-Cookie").split(";")[0];
        return new Cookie(AuthService.COOKIE,cookie.substring(AuthService.COOKIE.length()+1));
    }
    @Test void cloudChatWorksWithoutCloudEmbeddingAndModeIsDisclosed() throws Exception {
        Cookie admin=login("admin","MixedAdmin@123456"),student=login("student","MixedStudent@123456");
        mvc.perform(get("/api/auth/info")).andExpect(jsonPath("$.data.demo").value(false)).andExpect(jsonPath("$.data.localEmbedding").value(true));
        var upload=mvc.perform(multipart("/api/kb/upload").file(new MockMultipartFile("file","test.txt","text/plain",
            "星河阅览室开放时间为周一至周五09:00至17:00。此为软件联调样例，不代表真实规定。".getBytes(StandardCharsets.UTF_8)))
            .cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk()).andReturn();
        long id=json.readTree(upload.getResponse().getContentAsString()).get("data").get("id").asLong();
        long deadline=System.currentTimeMillis()+10000;
        while (!"READY".equals(docs.selectById(id).getStatus()) && System.currentTimeMillis()<deadline) Thread.sleep(50);
        assertThat(docs.selectById(id).getStatus()).isEqualTo("READY");
        mvc.perform(post("/api/chat/ask").cookie(student).header("X-Requested-With","CampusQA").contentType("application/json")
            .content("{\"question\":\"星河阅览室开放时间是什么？\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.demo").value(false)).andExpect(jsonPath("$.data.fallback").value(false))
            .andExpect(jsonPath("$.data.references[0].docName").value("test.txt"));
        assertThat(embedCalls.get()).isZero();
        mvc.perform(get("/api/system/status").cookie(admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.embedding.host").value("本机"));
    }
}

