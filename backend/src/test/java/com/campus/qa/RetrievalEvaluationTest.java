package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.KnowledgeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:retrieval-eval;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/eval-test-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class RetrievalEvaluationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbChunkMapper chunks;
    @Autowired KnowledgeService knowledge;

    private Cookie login() throws Exception {
        var response = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(json.writeValueAsString(
                    Map.of("username", "admin", "password", "Admin@123456"))))
            .andExpect(status().isOk()).andReturn().getResponse();
        String value = response.getHeader("Set-Cookie").split(";")[0];
        return new Cookie(AuthService.COOKIE, value.substring(AuthService.COOKIE.length() + 1));
    }

    @Test
    void evaluationRunWritesLogsAndStatsAggregateByStrategy() throws Exception {
        Cookie admin = login();
        var document = knowledge.deposit("评估测试资料", "测试阅览室每周一至周五开放，预约请在服务台办理。本内容仅用于检索评估测试。");
        assertThat(document.getStatus()).isEqualTo("READY");
        KbChunk expected = chunks.selectList(new LambdaQueryWrapper<KbChunk>()
            .eq(KbChunk::getDocId, document.getId()).orderByAsc(KbChunk::getId).last("LIMIT 1")).get(0);
        String question = expected.getContent().substring(0, Math.min(20, expected.getContent().length()));

        String runBody = json.writeValueAsString(Map.of(
            "strategy", "KEYWORD",
            "topK", 3,
            "cases", List.of(
                Map.of("question", question, "expectedChunkId", expected.getId()),
                Map.of("question", question, "expectedChunkId", expected.getId()))));
        String runResponse = mvc.perform(post("/api/kb/eval/run").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json").content(runBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode run = json.readTree(runResponse).path("data");
        assertThat(run.path("total").asInt()).isEqualTo(2);
        assertThat(run.path("strategy").asText()).isEqualTo("KEYWORD");
        assertThat(run.path("topK").asInt()).isEqualTo(3);
        assertThat(run.has("alpha")).isFalse();
        assertThat(run.path("hits").get(0).path("hitRank").asInt()).isEqualTo(1);
        assertThat(run.path("metrics").path("top1Rate").asDouble()).isEqualTo(1.0);
        assertThat(run.path("metrics").path("top3Rate").asDouble()).isEqualTo(1.0);
        assertThat(run.path("metrics").path("mrr").asDouble()).isEqualTo(1.0);
        assertThat(run.path("hits").get(0).path("hitChunkIds").isArray()).isTrue();

        String statsResponse = mvc.perform(get("/api/kb/eval/stats").cookie(admin)
                .header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode stats = json.readTree(statsResponse).path("data");
        assertThat(stats.path("total").asLong()).isEqualTo(2);
        JsonNode row = stats.path("strategies").get(0);
        assertThat(row.path("strategy").asText()).isEqualTo("KEYWORD");
        assertThat(row.path("sampleCnt").asLong()).isEqualTo(2);
        assertThat(row.path("top1Rate").asDouble()).isEqualTo(1.0);
        assertThat(row.path("top3Rate").asDouble()).isEqualTo(1.0);
        assertThat(row.path("mrr").asDouble()).isEqualTo(1.0);

        String logsResponse = mvc.perform(get("/api/kb/eval/logs").cookie(admin)
                .header("X-Requested-With", "CampusQA")
                .param("strategy", "KEYWORD").param("limit", "10"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(logsResponse).path("data").size()).isEqualTo(2);

        String hybridBody = json.writeValueAsString(Map.of("strategy", "HYBRID", "topK", 3,
            "cases", List.of(Map.of("question", question, "expectedChunkId", expected.getId()))));
        String hybridResponse = mvc.perform(post("/api/kb/eval/run").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json").content(hybridBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode hybrid = json.readTree(hybridResponse).path("data");
        assertThat(hybrid.path("strategy").asText()).isEqualTo("HYBRID");
        assertThat(hybrid.path("hits").get(0).path("hitRank").asInt()).isEqualTo(1);
        String hybridLogs = mvc.perform(get("/api/kb/eval/logs").cookie(admin)
                .header("X-Requested-With", "CampusQA").param("strategy", "HYBRID"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(hybridLogs).path("data").size()).isEqualTo(1);
        String updatedStats = mvc.perform(get("/api/kb/eval/stats").cookie(admin)
                .header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(updatedStats).path("data").path("strategies").toString()).contains("HYBRID");
        String shortRun = json.writeValueAsString(Map.of("strategy", "KEYWORD", "topK", 1,
            "cases", List.of(Map.of("question", question, "expectedChunkId", expected.getId()))));
        String shortResponse = mvc.perform(post("/api/kb/eval/run").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json").content(shortRun))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(shortResponse).path("data").path("metrics").path("top3Rate").isNull()).isTrue();

        String rrfBody = json.writeValueAsString(Map.of("strategy", "BM25_RRF", "topK", 3,
            "cases", List.of(Map.of("question", question, "expectedChunkId", expected.getId()))));
        String rrfResponse = mvc.perform(post("/api/kb/eval/run").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json").content(rrfBody))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(rrfResponse).path("data").path("strategy").asText()).isEqualTo("BM25_RRF");
        String rrfLogs = mvc.perform(get("/api/kb/eval/logs").cookie(admin)
                .header("X-Requested-With", "CampusQA").param("strategy", "BM25_RRF"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(rrfLogs).path("data").size()).isEqualTo(1);
    }

    @Test
    void invalidEvaluationRequestsReturn400() throws Exception {
        Cookie admin = login();
        String missingExpected = json.writeValueAsString(Map.of(
            "strategy", "KEYWORD", "cases", List.of(Map.of("question", "图书馆"))));
        mvc.perform(post("/api/kb/eval/run").cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(missingExpected))
            .andExpect(status().isBadRequest());

        String invalidStrategy = json.writeValueAsString(Map.of(
            "strategy", "INVALID", "cases", List.of(Map.of("question", "图书馆", "expectedChunkId", 1))));
        mvc.perform(post("/api/kb/eval/run").cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(invalidStrategy))
            .andExpect(status().isBadRequest());

        String invalidTopK = json.writeValueAsString(Map.of(
            "strategy", "KEYWORD", "topK", 99,
            "cases", List.of(Map.of("question", "图书馆", "expectedChunkId", 1))));
        mvc.perform(post("/api/kb/eval/run").cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(invalidTopK))
            .andExpect(status().isBadRequest());
    }
}
