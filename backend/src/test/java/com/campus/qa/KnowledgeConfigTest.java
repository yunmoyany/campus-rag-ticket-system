package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Knowledge-base level RAG settings must drive ingestion and search instead of yml defaults. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:knowledge-config;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/config-test-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class KnowledgeConfigTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbKnowledgeBaseMapper bases;
    @Autowired KbDocumentMapper documents;
    @Autowired KbChunkMapper chunks;
    @Autowired com.campus.qa.service.rag.EmbeddingService embedding;

    private Cookie login() throws Exception {
        var response = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(json.writeValueAsString(
                    Map.of("username", "admin", "password", "Admin@123456"))))
            .andExpect(status().isOk()).andReturn().getResponse();
        String value = response.getHeader("Set-Cookie").split(";")[0];
        return new Cookie(AuthService.COOKIE, value.substring(AuthService.COOKIE.length() + 1));
    }

    private JsonNode search(Cookie admin, String body) throws Exception {
        String response = mvc.perform(post("/api/kb/search-test").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json").content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(response).path("data");
    }

    @Test
    void knowledgeBaseChunkAndTopKSettingsDriveIngestionAndSearch() throws Exception {
        Cookie admin = login();
        KbKnowledgeBase kb = bases.selectList(new LambdaQueryWrapper<KbKnowledgeBase>()
            .orderByAsc(KbKnowledgeBase::getId).last("LIMIT 1")).get(0);
        kb.setSplitStrategy("OVERLAP");
        kb.setChunkSize(40);
        kb.setChunkOverlap(5);
        kb.setTopK(1);
        bases.updateById(kb);

        String text = ("星际观测站周末预约办法：学生需在每周四之前通过校园服务平台提交申请，审核通过后凭短信入场。"
            + "观测站每次最多接待三十人，雨天活动取消并另行通知。预约成功后名额不得转让。").repeat(2);
        var file = new MockMultipartFile("file", "预约办法.txt", "text/plain", text.getBytes(StandardCharsets.UTF_8));
        String uploaded = mvc.perform(multipart("/api/kb/upload").file(file).cookie(admin)
                .header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long docId = json.readTree(uploaded).path("data").path("id").asLong();

        KbDocument doc = null;
        for (int i = 0; i < 100; i++) {
            doc = documents.selectById(docId);
            if (doc != null && (KbDocument.READY.equals(doc.getStatus()) || KbDocument.FAILED.equals(doc.getStatus()))) break;
            Thread.sleep(100);
        }
        assertThat(doc).isNotNull();
        assertThat(doc.getStatus()).isEqualTo(KbDocument.READY);

        var stored = chunks.selectList(new LambdaQueryWrapper<KbChunk>()
            .eq(KbChunk::getDocId, docId).orderByAsc(KbChunk::getChunkIndex));
        assertThat(stored).hasSizeGreaterThan(1);
        assertThat(stored).allSatisfy(c -> assertThat(c.getContent().length()).isLessThanOrEqualTo(40));

        JsonNode fallback = search(admin, "{\"question\":\"星际观测站预约\",\"strategy\":\"KEYWORD\"}");
        assertThat(fallback.path("topK").asInt()).isEqualTo(1);
        assertThat(fallback.path("results").size()).isEqualTo(1);

        JsonNode overridden = search(admin,
            "{\"question\":\"星际观测站预约\",\"strategy\":\"KEYWORD\",\"topK\":2}");
        assertThat(overridden.path("topK").asInt()).isEqualTo(2);
        assertThat(overridden.has("alpha")).isFalse();
        assertThat(overridden.path("results").size()).isBetween(1, 2);

        // Exercise both SQL projections against H2, including unchanged visibility filters.
        var keywordRows = chunks.selectReadyChunks(kb.getId(), embedding.signature(), false);
        var vectorRows = chunks.selectReadyChunks(kb.getId(), embedding.signature(), true);
        assertThat(keywordRows).isNotEmpty().allSatisfy(c -> assertThat(c.getEmbedding()).isNull());
        assertThat(vectorRows).hasSize(keywordRows.size())
            .allSatisfy(c -> assertThat(c.getEmbedding()).isNotBlank());
        assertThat(chunks.selectReadyChunks(kb.getId(), "outdated-model", false)).isEmpty();
        doc.setStatus(KbDocument.FAILED); documents.updateById(doc);
        assertThat(chunks.selectReadyChunks(kb.getId(), embedding.signature(), false))
            .noneMatch(c -> c.getDocId().equals(docId));
    }
}
