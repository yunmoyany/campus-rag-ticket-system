package com.campus.qa;

import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.mapper.KbDocumentMapper;
import com.campus.qa.service.KnowledgeService;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:campus-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/test-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class CampusFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbDocumentMapper docs;
    @Autowired KnowledgeService knowledge;

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of("username",username,"password",password))))
            .andExpect(status().isOk()).andReturn();
        String cookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(cookie).contains("HttpOnly","SameSite=Strict","Path=/api");
        return new Cookie(AuthService.COOKIE,cookie.split(";")[0].substring(AuthService.COOKIE.length()+1));
    }
    private JsonNode send(String url,Object body,Cookie cookie) throws Exception {
        return json.readTree(mvc.perform(post(url).cookie(cookie).header("X-Requested-With","CampusQA")
            .contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }
    @Test void loginAndRolesAreEnforced() throws Exception {
        mvc.perform(get("/api/ticket")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login").header("X-Requested-With","CampusQA").contentType("application/json")
            .content("{\"username\":\"admin\",\"password\":\"incorrect\"}")).andExpect(status().isUnauthorized());
        Cookie student = login("student","Student@123456");
        mvc.perform(get("/api/kb/documents").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(post("/api/ticket/admin/1/reply").cookie(student).header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"content\":\"伪造回复\",\"resolve\":true}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").cookie(student)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.role").value("STUDENT")).andExpect(jsonPath("$.data.password").doesNotExist());
    }
    @Test void rememberedLoginHasMatchingExpiryAndCanBeRevoked() throws Exception {
        var result = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of(
                "username", "student", "password", "Student@123456", "remember", true))))
            .andExpect(status().isOk()).andReturn();
        String header = result.getResponse().getHeader("Set-Cookie");
        assertThat(header).contains("Max-Age=2592000", "HttpOnly", "SameSite=Strict");
        String value = header.split(";")[0].substring(AuthService.COOKIE.length() + 1);
        JsonNode claims = json.readTree(java.util.Base64.getUrlDecoder().decode(value.split("\\.")[1]));
        assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(2592000);
        Cookie cookie = new Cookie(AuthService.COOKIE, value);
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").cookie(cookie).header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }
    @Test void questionTicketKnowledgeLoopAndOwnership() throws Exception {
        Cookie student = login("student","Student@123456"), other = login("student02","Student@123456"), admin = login("admin","Admin@123456");
        String question = "星河观测站周末预约办法是什么？";
        JsonNode answer = send("/api/chat/ask",Map.of("question",question),student);
        assertThat(answer.get("fallback").asBoolean()).isTrue();
        assertThat(answer.get("demo").asBoolean()).isTrue();
        long message = answer.get("messageId").asLong();
        JsonNode ticket = send("/api/ticket",Map.of("messageId",message,"userId",999),student);
        long id = ticket.get("id").asLong();
        assertThat(send("/api/ticket",Map.of("messageId",message),student).get("id").asLong()).isEqualTo(id);
        mvc.perform(get("/api/ticket/"+id).cookie(other)).andExpect(status().isNotFound());
        mvc.perform(post("/api/ticket").cookie(other).header("X-Requested-With","CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("messageId",message)))).andExpect(status().isForbidden());
        mvc.perform(post("/api/ticket/admin/"+id+"/deposit").cookie(admin).header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"title\":\"提前入库\",\"content\":\"还未解决\",\"confirmed\":true}")).andExpect(status().isBadRequest());
        send("/api/ticket/admin/"+id+"/start",Map.of(),admin);
        send("/api/ticket/admin/"+id+"/reply",Map.of("content","星河观测站周末预约需在周四之前提交申请，管理员审核后开放入场。","resolve",true),admin);
        mvc.perform(post("/api/ticket/admin/"+id+"/deposit").cookie(admin).header("X-Requested-With","CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("title",question,"content","申请说明","confirmed",false)))).andExpect(status().isBadRequest());
        JsonNode doc = send("/api/ticket/admin/"+id+"/deposit",Map.of("title",question,
            "content","星河观测站周末预约需在周四之前提交申请，管理员审核后开放入场。","confirmed",true),admin);
        assertThat(doc.get("status").asText()).isEqualTo("READY");
        JsonNode answered = send("/api/chat/ask",Map.of("question",question),student);
        assertThat(answered.get("fallback").asBoolean()).isFalse();
        assertThat(answered.get("answer").asText()).contains("周四之前提交申请");
        assertThat(answered.get("references").get(0).get("docName").asText()).contains("星河观测站");
        assertThat(answered.toString()).doesNotContain("embedding","password");
        mvc.perform(delete("/api/kb/documents/"+doc.get("id").asLong()).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk());
        assertThat(send("/api/chat/ask",Map.of("question",question),student).get("fallback").asBoolean()).isTrue();
    }
    @Test void documentUploadPreservesPdfPageAndRejectsUnsupportedFiles() throws Exception {
        Cookie admin = login("admin","Admin@123456");
        var bad = new MockMultipartFile("file","unsafe.exe","application/octet-stream",new byte[]{1});
        mvc.perform(multipart("/api/kb/upload").file(bad).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isBadRequest());
        byte[] bytes;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage()); PDPage second = new PDPage(); doc.addPage(second);
            try (PDPageContentStream text = new PDPageContentStream(doc,second)) {
                text.beginText(); text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                text.newLineAtOffset(50,700); text.showText("Observatory booking opens every Thursday for all campus students."); text.endText();
            }
            doc.save(out); bytes = out.toByteArray();
        }
        MvcResult upload = mvc.perform(multipart("/api/kb/upload").file(new MockMultipartFile("file","booking.pdf","application/pdf",bytes))
            .cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk()).andReturn();
        long id = json.readTree(upload.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data").get("id").asLong();
        KbDocument doc = awaitDoc(id);
        assertThat(doc.getStatus()).isEqualTo("READY");
        mvc.perform(get("/api/kb/documents/"+id+"/chunks").cookie(admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].pageNo").value(2)).andExpect(jsonPath("$.data[0].embedding").isEmpty());
        mvc.perform(delete("/api/kb/documents/"+id).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk());
    }
    @Test void failedImportCanBeRetriedAndStreamCompletes() throws Exception {
        Cookie admin = login("admin","Admin@123456");
        var fixture = knowledge.deposit("校园卡挂失测试", "校园卡遗失后可在校园服务平台办理挂失，再到服务大厅申请补办。此资料仅供测试。");
        assertThat(fixture.getStatus()).isEqualTo("READY");
        MvcResult uploaded = mvc.perform(multipart("/api/kb/upload").file(new MockMultipartFile("file","scan.pdf","application/pdf","not a pdf".getBytes()))
            .cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk()).andReturn();
        long id = json.readTree(uploaded.getResponse().getContentAsString()).get("data").get("id").asLong();
        assertThat(awaitDoc(id).getStatus()).isEqualTo("FAILED");
        send("/api/kb/documents/"+id+"/reindex",Map.of(),admin);
        assertThat(awaitDoc(id).getStatus()).isEqualTo("FAILED");
        MvcResult stream = mvc.perform(post("/api/chat/stream").cookie(admin).header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"question\":\"校园卡遗失怎么挂失？\"}")).andExpect(request().asyncStarted()).andReturn();
        stream.getAsyncResult(15000);
        String result = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result).contains("event:references","event:token","event:done","校园卡");
        mvc.perform(delete("/api/kb/documents/"+id).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk());
        mvc.perform(delete("/api/kb/documents/"+fixture.getId()).cookie(admin).header("X-Requested-With","CampusQA")).andExpect(status().isOk());
    }

    @Test void simultaneousHandoffsReturnOneTicket() throws Exception {
        Cookie student = login("student","Student@123456");
        long message = send("/api/chat/ask",Map.of("question","校园卡挂失怎么办？"),student).get("messageId").asLong();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Long> task = () -> send("/api/ticket",Map.of("messageId",message),student).get("id").asLong();
            var first = pool.submit(task); var second = pool.submit(task);
            assertThat(first.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(second.get(10,java.util.concurrent.TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }
    @Test void logoutExpiresCookieAndTamperedTokenIsRejected() throws Exception {
        Cookie student = login("student","Student@123456");
        mvc.perform(post("/api/auth/logout").cookie(student).header("X-Requested-With","CampusQA"))
            .andExpect(status().isOk()).andExpect(header().string("Set-Cookie",org.hamcrest.Matchers.containsString("Max-Age=0")));
        String[] parts = student.getValue().split("\\.");
        parts[2] = (parts[2].charAt(0) == 'A' ? "B" : "A") + parts[2].substring(1);
        mvc.perform(get("/api/auth/me").cookie(new Cookie(AuthService.COOKIE,String.join(".",parts)))).andExpect(status().isUnauthorized());
    }

    private KbDocument awaitDoc(long id) throws InterruptedException {
        long until = System.currentTimeMillis()+15000;
        KbDocument doc;
        do {
            doc = docs.selectById(id);
            if ("READY".equals(doc.getStatus()) || "FAILED".equals(doc.getStatus())) return doc;
            Thread.sleep(50);
        } while(System.currentTimeMillis()<until);
        throw new AssertionError("文档处理超时");
    }
}


