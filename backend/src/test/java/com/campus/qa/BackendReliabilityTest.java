package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.AuthService;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:backend-reliability;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/reliability-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class BackendReliabilityTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TicketService service;
    @Autowired TicketMapper tickets;
    @Autowired TicketRecordMapper records;
    @Autowired SysUserMapper users;
    @Autowired ChatHistoryService history;
    @Autowired ChatSessionMapper sessions;
    @Autowired ChatMessageMapper messages;
    @Autowired KnowledgeService knowledge;
    @Autowired PlatformTransactionManager transactions;
    @Autowired RetrievalEvaluationService evaluation;
    @Autowired KbChunkMapper chunks;
    @Autowired QaEvalLogMapper evaluations;
    @Autowired KbDocumentMapper coverageDocuments;
    @Autowired com.campus.qa.service.rag.EmbeddingService embedding;
    @org.springframework.boot.test.mock.mockito.SpyBean com.campus.qa.service.rag.Retriever retriever;

    private SysUser user(String username) {
        return users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
    }
    private Cookie login(String username) throws Exception {
        var response = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of("username", username,
                "password", username.equals("admin") ? "Admin@123456" : "Student@123456"))))
            .andExpect(status().isOk()).andReturn().getResponse();
        String value = response.getHeader("Set-Cookie").split(";")[0].substring(AuthService.COOKIE.length() + 1);
        return new Cookie(AuthService.COOKIE, value);
    }

    @Test @Transactional void paginationSearchCountsAndOwnershipCoverMoreThan200Tickets() throws Exception {
        SysUser student = user("student"), other = user("student02");
        String prefix = "分页验证" + UUID.randomUUID();
        for (int i = 0; i < 205; i++) service.create(student.getId(), prefix + i, "分页验证内容", null);
        service.create(other.getId(), prefix + "其他学生", "不可被学生查询", null);
        Cookie cookie = login("student");
        var response = mvc.perform(get("/api/ticket/page").cookie(cookie).param("keyword", prefix)
            .param("page", "11").param("size", "20")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(205)).andExpect(jsonPath("$.data.records.length()").value(5))
            .andExpect(jsonPath("$.data.page").value(11)).andReturn();
        var data = json.readTree(response.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
        assertThat(data.get("records").get(4).get("title").asText()).isEqualTo(prefix + "0");
        long pending = tickets.selectCount(new LambdaQueryWrapper<Ticket>().eq(Ticket::getUserId, student.getId()).eq(Ticket::getStatus, "PENDING"));
        assertThat(data.get("counts").get("PENDING").asLong()).isEqualTo(pending);
        mvc.perform(get("/api/ticket/page").cookie(cookie).param("keyword", prefix).param("status", "RESOLVED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0))
            .andExpect(jsonPath("$.data.counts.PENDING").value(pending));
        mvc.perform(get("/api/ticket/page").cookie(login("admin")).param("keyword", prefix))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(206));
    }

    @Test @Transactional void wildcardSearchIsLiteralAndTicketNumberIsSearchable() throws Exception {
        var student = user("student");
        var ticket = service.create(student.getId(), "通配符100%_!", "检索验证", null);
        service.create(student.getId(), "通配符100ABC", "不匹配", null);
        Cookie cookie = login("student");
        mvc.perform(get("/api/ticket/page").cookie(cookie).param("keyword", "%_!"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.records[0].id").value(ticket.getId()));
        mvc.perform(get("/api/ticket/page").cookie(cookie).param("keyword", ticket.getTicketNo()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
    }

    @Test void invalidRequestsReturn400InsteadOf500() throws Exception {
        Cookie cookie = login("admin");
        for (var params : List.of(Map.of("page", "0"), Map.of("size", "101"), Map.of("page", "abc"),
                Map.of("status", "CLOSED"), Map.of("keyword", "a".repeat(101)))) {
            var request = get("/api/ticket/page").cookie(cookie);
            params.forEach(request::param);
            mvc.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        }
        mvc.perform(get("/api/ticket/not-a-number").cookie(cookie)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/ticket").cookie(cookie).header("X-Requested-With", "CampusQA")
            .contentType("application/json").content("{"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        mvc.perform(multipart("/api/kb/upload").cookie(cookie).header("X-Requested-With", "CampusQA"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ticket").cookie(cookie).header("X-Requested-With", "CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of("title", "字".repeat(101), "content", "内容"))))
            .andExpect(status().isBadRequest());
    }
    @Test void routingAndContentErrorsUseTheirActualHttpStatus() throws Exception {
        Cookie admin = login("admin");
        mvc.perform(get("/api/missing-endpoint").cookie(admin)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
        mvc.perform(get("/api/auth/login")).andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value(405));
        mvc.perform(post("/api/ticket").cookie(admin).header("X-Requested-With", "CampusQA")
            .contentType("text/plain").content("wrong type")).andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(415));
    }

    @Test void matrixParametersCannotBypassAdminAuthorization() throws Exception {
        Cookie student = login("student"), admin = login("admin");
        for (String path : List.of("/api/kb;v=1/documents", "/api/system;v=1/status",
                "/api/kb/eval/stats", "/api/kb;v=1/eval/logs")) {
            mvc.perform(get(path).cookie(student)).andExpect(status().isForbidden());
            mvc.perform(get(path).cookie(admin)).andExpect(status().isOk());
        }
        mvc.perform(post("/api/ticket/admin;v=1/1/reply").cookie(student).header("X-Requested-With", "CampusQA")
            .contentType("application/json").content("{\"content\":\"伪造回复\",\"resolve\":true}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth;v=1/info")).andExpect(status().isOk());
    }

    @Test @Transactional void studentsSeeOnlyUsableCoverageAndMatchingSuggestions() throws Exception {
        mvc.perform(get("/api/chat/knowledge-status")).andExpect(status().isUnauthorized());
        int before = ((Number) knowledge.coverage().get("readyDocuments")).intValue();
        String signature = embedding.signature();
        for (String name : List.of("【真实资料-北大】图书借阅与续借.txt", "【真实资料-北大】校园卡挂失与补办.txt")) {
            KbDocument doc = new KbDocument(); doc.setKbId(knowledge.getDefaultKbId()); doc.setFileName(name);
            doc.setStatus("READY"); doc.setEmbeddingSignature(name.contains("图书借阅") ? signature : "old-model");
            doc.setFilePath("private-server-path"); coverageDocuments.insert(doc);
        }
        var response = mvc.perform(get("/api/chat/knowledge-status").cookie(login("student")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.readyDocuments").value(before + 1))
            .andExpect(jsonPath("$.data.demoMaterials").value(false))
            .andExpect(jsonPath("$.data.suggestions[0]").value("北京大学图书馆本科生最多借多少本书？")).andReturn();
        String body = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("private-server-path", "embeddingSignature", "校园卡挂失与补办");
        assertThat(json.readTree(body).path("data").path("suggestions")).hasSize(2);
    }

    @Test void overloadedChatQueueReturnsRetryable503() {
        var controller = new com.campus.qa.controller.ChatController(null,
            task -> { throw new RejectedExecutionException("queue full"); });
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute("currentUser", user("student"));
        assertThatThrownBy(() -> controller.stream(new com.campus.qa.controller.ChatController.Question("校园服务"), request))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
    }

    @Test void failedEvaluationBatchDoesNotLeavePartialLogs() {
        var doc = knowledge.deposit("检索测试条目", "这是一条用于检验检索评估事务回滚的测试资料。");
        long chunkId = knowledge.listChunks(doc.getId()).get(0).getId();
        long before = evaluations.selectCount(null);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        org.mockito.Mockito.doAnswer(invocation -> {
            if (calls.incrementAndGet() == 2) throw new IllegalStateException("模拟第二次检索失败");
            return List.of();
        }).when(retriever).search(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.eq("KEYWORD"), org.mockito.ArgumentMatchers.eq(3));
        assertThatThrownBy(() -> evaluation.run("KEYWORD", 3, List.of(
            new RetrievalEvaluationService.Case("第一条问题", chunkId), new RetrievalEvaluationService.Case("第二条问题", chunkId))))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        assertThat(evaluations.selectCount(null)).isEqualTo(before);
    }

    @Test void nullEvaluationCaseIsAClientError() throws Exception {
        mvc.perform(post("/api/kb/eval/run").cookie(login("admin")).header("X-Requested-With", "CampusQA")
            .contentType("application/json").content("{\"strategy\":\"KEYWORD\",\"cases\":[null]}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
    }

    @Test void oversizedTextIsRejectedBeforeIndexing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        var file = temp.resolve("large.txt");
        java.nio.file.Files.writeString(file, "文".repeat(1000001), StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new com.campus.qa.service.rag.DocumentParser().parsePages(file.toString()))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("文字量过大");
    }

    @Test void serviceLayerAlsoEnforcesAdminPermissions() {
        var student = user("student");
        var ticket = service.create(student.getId(), "权限检查", "学生自己的工单", null);
        assertThatThrownBy(() -> service.start(ticket.getId(), student)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.reply(ticket.getId(), student, "伪造回复", true)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.deposit(ticket.getId(), student, "问题", "答案")).isInstanceOf(ApiException.class);
        assertThat(tickets.selectById(ticket.getId()).getStatus()).isEqualTo("PENDING");
        assertThat(records.selectCount(new LambdaQueryWrapper<TicketRecord>().eq(TicketRecord::getTicketId, ticket.getId()))).isEqualTo(1);
    }

    @Test void replyWaitsForResolutionAndDoesNotAppendToResolvedTicket() throws Exception {
        var student = user("student"); var admin = user("admin");
        var ticket = service.create(student.getId(), "并发处理", "检查解决后的回复", null);
        service.start(ticket.getId(), admin);
        var pool = Executors.newSingleThreadExecutor();
        var submitted = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Future<Ticket>> future = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                tickets.selectForUpdate(ticket.getId());
                future.set(pool.submit(() -> {
                    submitted.countDown();
                    return service.reply(ticket.getId(), admin, "不应写入", false);
                }));
                try {
                    assertThat(submitted.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThatThrownBy(() -> future.get().get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                } catch (InterruptedException e) { throw new RuntimeException(e); }
                service.reply(ticket.getId(), admin, "已核实并解决", true);
            });
            assertThatThrownBy(() -> future.get().get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(IllegalStateException.class);
            var actions = records.selectList(new LambdaQueryWrapper<TicketRecord>().eq(TicketRecord::getTicketId, ticket.getId()).orderByAsc(TicketRecord::getId));
            assertThat(actions).extracting(TicketRecord::getAction).containsExactly("CREATE", "ASSIGN", "RESOLVE");
        } finally { pool.shutdownNow(); }
    }

    @Test void answerPersistenceRollsBackAllRowsOnFailure() {
        long beforeSessions = sessions.selectCount(null), beforeMessages = messages.selectCount(null);
        assertThatThrownBy(() -> history.save(user("student").getId(), knowledge.getDefaultKbId(),
            "事务回滚验证", null, "[]", 0, 1)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(sessions.selectCount(null)).isEqualTo(beforeSessions);
        assertThat(messages.selectCount(null)).isEqualTo(beforeMessages);
        var saved = history.save(user("student").getId(), knowledge.getDefaultKbId(), "完整问答", "有效回答", "[]", 0, 1);
        assertThat(sessions.selectById(saved.sessionId())).isNotNull();
        assertThat(messages.selectById(saved.messageId()).getContent()).isEqualTo("有效回答");
        assertThat(messages.selectCount(new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getSessionId, saved.sessionId()))).isEqualTo(2);
    }

    @Test void firstReplyReturnsPersistedAssignmentAndDepositHidesServerPaths() throws Exception {
        var admin = user("admin");
        var ticket = service.create(user("student").getId(), "工单响应", "检查回复和知识入库", null);
        var reply = service.reply(ticket.getId(), admin, "正在核实", false);
        assertThat(reply.getAssigneeId()).isEqualTo(admin.getId());
        assertThat(reply.getAssignTime()).isNotNull();
        service.reply(ticket.getId(), admin, "图书馆开放时间请查询学校公告。", true);
        var doc = service.deposit(ticket.getId(), admin, "图书馆公告", "图书馆开放时间请查询学校正式公告。");
        assertThat(doc.getFilePath()).isNull();
        assertThat(doc.getEmbeddingSignature()).isNull();
        assertThat(doc.getStatus()).isEqualTo("READY");
        knowledge.deleteDocument(doc.getId());
    }
}
