package com.campus.qa;
import com.campus.qa.auth.AuthService;
import com.campus.qa.config.LlmProperties;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.mapper.KbDocumentMapper;
import com.fasterxml.jackson.databind.*;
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
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:cloud-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/cloud-test-uploads",
    "jwt.secret=cloud-test-secret-is-at-least-thirty-two-bytes",
    "ADMIN_PASSWORD=CloudAdmin@123456", "STUDENT_PASSWORD=CloudStudent@123456",
    "app.llm.chat-api-key=cloud-test-private-key", "app.llm.embed-api-key=cloud-test-private-key",
    "app.llm.chat-model=stub-chat", "app.llm.embed-model=stub-embedding", "app.llm.embed-dim=3"
})
@AutoConfigureMockMvc
@ActiveProfiles("local-ai")
class CloudFlowTest {
    static final AtomicInteger embeddingRequests = new AtomicInteger();
    static HttpServer provider = startProvider();
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbDocumentMapper docs;
    @Autowired LlmProperties config;
    @DynamicPropertySource static void urls(DynamicPropertyRegistry registry) {
        String base="http://127.0.0.1:"+provider.getAddress().getPort();
        registry.add("app.llm.chat-base-url",()->base); registry.add("app.llm.embed-base-url",()->base);
    }
    static HttpServer startProvider() {
        try {
            HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/embeddings",r->{
                embeddingRequests.incrementAndGet();
                String request=new String(r.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                assertThat(request).contains("\"dimensions\":3");
                byte[] bytes="{\"data\":[{\"index\":0,\"embedding\":[1,0,0]}]}".getBytes(StandardCharsets.UTF_8);
                r.sendResponseHeaders(200,bytes.length); r.getResponseBody().write(bytes); r.close();
            });
            server.createContext("/chat/completions",r->{
                String request=new String(r.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                assertThat(request).contains("stub-chat");
                byte[] bytes=("data: {\"choices\":[{\"delta\":{\"content\":\"请到校园服务大厅办理。[来源: 1]\"}}]}\n\n"+
                    "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
                r.getResponseHeaders().set("Content-Type","text/event-stream");
                r.sendResponseHeaders(200,bytes.length); r.getResponseBody().write(bytes); r.close();
            });
            server.start(); return server;
        } catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll static void stopProvider() { provider.stop(0); }
    Cookie login(String name,String password) throws Exception {
        MvcResult result=mvc.perform(post("/api/auth/login").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of("username",name,"password",password))))
            .andExpect(status().isOk()).andReturn();
        String cookie=result.getResponse().getHeader("Set-Cookie").split(";")[0];
        return new Cookie(AuthService.COOKIE,cookie.substring(AuthService.COOKIE.length()+1));
    }
    JsonNode send(String path,Object body,Cookie cookie) throws Exception {
        return json.readTree(mvc.perform(post(path).cookie(cookie).header("X-Requested-With","CampusQA").contentType("application/json")
            .content(json.writeValueAsString(body))).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }
    @Test void realClientModeUploadsAnswersDetectsStaleIndexAndRebuilds() throws Exception {
        Cookie admin=login("admin","CloudAdmin@123456"),student=login("student","CloudStudent@123456");
        mvc.perform(get("/api/system/status").cookie(student)).andExpect(status().isForbidden());
        String status=mvc.perform(get("/api/system/status").cookie(admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(status).contains("\"demo\":false","H2","stub-chat").doesNotContain("cloud-test-private-key","CloudAdmin");
        var checks=send("/api/system/check-models",Map.of(),admin);
        assertThat(checks.get("embeddingOk").asBoolean()).isTrue(); assertThat(checks.get("chatOk").asBoolean()).isTrue();
        MvcResult upload=mvc.perform(multipart("/api/kb/upload").file(new MockMultipartFile("file","cloud-guide.txt","text/plain",
            "办理校园服务事项，请携带学生证到校园服务大厅提交申请，工作人员核实后受理。".getBytes(StandardCharsets.UTF_8)))
            .cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk()).andReturn();
        long id=json.readTree(upload.getResponse().getContentAsString()).get("data").get("id").asLong();
        awaitReady(id);
        var answer=send("/api/chat/ask",Map.of("question","校园服务事项在哪里办理？"),student);
        assertThat(answer.get("demo").asBoolean()).isFalse();
        assertThat(answer.get("answer").asText()).contains("服务大厅"); assertThat(answer.get("references").size()).isEqualTo(1);
        String original=config.getEmbedModel();
        try {
            config.setEmbedModel("another-model-with-same-dimension");
            var stale=send("/api/chat/ask",Map.of("question","校园服务事项在哪里办理？"),student);
            assertThat(stale.get("fallback").asBoolean()).isTrue();
            mvc.perform(get("/api/kb/documents").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("STALE"));
            send("/api/kb/documents/"+id+"/reindex",Map.of(),admin);
            awaitReady(id);
            assertThat(send("/api/chat/ask",Map.of("question","校园服务事项在哪里办理？"),student).get("fallback").asBoolean()).isFalse();
        } finally { config.setEmbedModel(original); }
        mvc.perform(delete("/api/kb/documents/"+id).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk());
    }
    void awaitReady(long id) throws Exception {
        long end=System.currentTimeMillis()+15000;
        while(System.currentTimeMillis()<end) {
            var doc=docs.selectById(id);
            if (KbDocument.READY.equals(doc.getStatus())) return;
            if (KbDocument.FAILED.equals(doc.getStatus())) throw new AssertionError(doc.getErrorMsg());
            Thread.sleep(50);
        }
        throw new AssertionError("文档处理超时");
    }
}

