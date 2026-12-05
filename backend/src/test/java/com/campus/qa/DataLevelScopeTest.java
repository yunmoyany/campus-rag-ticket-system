package com.campus.qa;

import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.mapper.KbDocumentMapper;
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
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 数据分级在入库与检索链路上的行为：
 * 1. 核心数据（CORE）不切片、不向量化，仅保存原文供管理员在资料管理查阅，问到核心数据时明确拒答并转工单；
 * 2. 办公信息（OFFICE）正常切片，登录后可见，游客不可见；
 * 3. PUBLIC 与 OFFICE 切换无需重建索引；切为 CORE 立即清理切片，从 CORE 切出自动重建切片。
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:data-level-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/data-level-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class DataLevelScopeTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired KbDocumentMapper documents;

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
                .contentType("application/json").content(json.writeValueAsString(Map.of("username", username, "password", password))))
            .andExpect(status().isOk()).andReturn();
        String cookie = result.getResponse().getHeader("Set-Cookie");
        return new Cookie(AuthService.COOKIE, cookie.split(";")[0].substring(AuthService.COOKIE.length() + 1));
    }

    private JsonNode data(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }

    /** 上传一份资料并等待解析完成，返回文档 id。 */
    private long upload(Cookie admin, String fileName, String body, String visibility) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", fileName, "text/plain", body.getBytes(StandardCharsets.UTF_8));
        JsonNode doc = data(mvc.perform(multipart("/api/kb/upload").file(file).param("visibility", visibility)
                .cookie(admin).header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andReturn());
        long id = doc.get("id").asLong();
        for (int i = 0; i < 100; i++) {
            KbDocument current = documents.selectById(id);
            if (KbDocument.READY.equals(current.getStatus()) || KbDocument.FAILED.equals(current.getStatus())) break;
            Thread.sleep(100);
        }
        assertThat(documents.selectById(id).getStatus()).isEqualTo(KbDocument.READY);
        return id;
    }

    private JsonNode search(Cookie admin, String question, String level) throws Exception {
        return data(mvc.perform(post("/api/kb/search-test").cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("question", question, "strategy", "HYBRID", "topK", 5, "level", level))))
            .andExpect(status().isOk()).andReturn());
    }

    @Test
    void coreDataIsNeverRetrievedButGuidesUserToTicket() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        String title = "2026级学生学业成绩排名名单（内部）";
        long id = upload(admin, title + ".txt",
            "2026级学生学业成绩排名名单\n学号 姓名 平均分 排名\n本资料属核心数据，仅供教务内部核对。", "CORE");

        KbDocument saved = documents.selectById(id);
        assertThat(saved.getVisibility()).isEqualTo("CORE");
        assertThat(saved.getChunkCount()).isZero();

        // 管理员在资料管理中仍可直接查看核心资料原文
        JsonNode textData = data(mvc.perform(get("/api/kb/documents/" + id + "/text").cookie(admin))
            .andExpect(status().isOk()).andReturn());
        assertThat(textData.get("text").asText()).contains("2026级学生学业成绩排名名单");

        // 游客提问：不检索核心数据，回答明确说明原因并要求走工单
        JsonNode guest = data(mvc.perform(post("/api/public/chat/ask").header("X-Requested-With", "CampusQA")
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("question", "2026级学生学业成绩排名名单在哪里可以查到"))))
            .andExpect(status().isOk()).andReturn());
        assertThat(guest.get("fallback").asBoolean()).isTrue();
        assertThat(guest.get("fallbackReason").asText()).isEqualTo("CORE_DATA");
        assertThat(guest.get("references")).isEmpty();
        assertThat(guest.get("answer").asText()).contains("核心数据");

        // 登录用户同样拿不到核心数据：分级与角色无关，只与"是否允许自动回答"有关
        Cookie student = login("student", "Student@123456");
        JsonNode logged = data(mvc.perform(post("/api/chat/ask").cookie(student).header("X-Requested-With", "CampusQA")
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("question", "2026级学生学业成绩排名名单在哪里可以查到"))))
            .andExpect(status().isOk()).andReturn());
        assertThat(logged.get("fallbackReason").asText()).isEqualTo("CORE_DATA");
        assertThat(logged.get("references")).isEmpty();

        // 核心数据物理不切片，因此检索测试也查不到任何切片
        JsonNode asCore = search(admin, "2026级学生学业成绩排名名单", "CORE");
        assertThat(asCore.get("results")).isEmpty();
    }

    @Test
    void officeDataIsHiddenFromGuestAndVisibleAfterLogin() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        String title = "教职工季度考勤实施细则";
        upload(admin, title + ".txt",
            "教职工季度考勤实施细则\n季度考勤系数按 0.8 至 1.2 浮动，由所在部门核算后报人事处备案。", "OFFICE");

        JsonNode asPublic = search(admin, "季度考勤系数怎么算", "PUBLIC");
        assertThat(asPublic.get("results")).noneMatch(r -> r.get("docName").asText().contains(title));

        JsonNode asOffice = search(admin, "季度考勤系数怎么算", "OFFICE");
        assertThat(asOffice.get("results")).anyMatch(r -> r.get("docName").asText().contains(title));
    }

    @Test
    void changingLevelTakesEffectWithoutReindex() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        String title = "校园停车收费临时办法";
        long id = upload(admin, title + ".txt", "校园停车收费临时办法\n校外车辆每小时 3 元，校内登记车辆免费。", "PUBLIC");

        assertThat(search(admin, "校园停车收费", "PUBLIC").get("results")).isNotEmpty();
        assertThat(search(admin, "校园停车收费", "CORE").get("results")).isEmpty();

        JsonNode updated = data(mvc.perform(patch("/api/kb/documents/" + id + "/visibility")
                .cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content("{\"visibility\":\"CORE\"}"))
            .andExpect(status().isOk()).andReturn());
        assertThat(updated.get("visibility").asText()).isEqualTo("CORE");
        assertThat(updated.get("chunkCount").asInt()).isZero();

        // 切为 CORE 后物理清理切片，公开与核心口径均检索不到该文档
        assertThat(search(admin, "校园停车收费", "PUBLIC").get("results"))
            .noneMatch(r -> r.get("docName").asText().contains(title));
        assertThat(search(admin, "校园停车收费", "CORE").get("results"))
            .noneMatch(r -> r.get("docName").asText().contains(title));

        // 切回 PUBLIC 后自动触发重新切片并恢复可检索
        mvc.perform(patch("/api/kb/documents/" + id + "/visibility")
                .cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content("{\"visibility\":\"PUBLIC\"}"))
            .andExpect(status().isOk());
        for (int i = 0; i < 100; i++) {
            KbDocument current = documents.selectById(id);
            if (KbDocument.READY.equals(current.getStatus()) && current.getChunkCount() != null && current.getChunkCount() > 0) break;
            Thread.sleep(100);
        }
        assertThat(documents.selectById(id).getChunkCount()).isGreaterThan(0);
        assertThat(search(admin, "校园停车收费", "PUBLIC").get("results"))
            .anyMatch(r -> r.get("docName").asText().contains(title));

        mvc.perform(patch("/api/kb/documents/" + id + "/visibility").cookie(admin)
                .header("X-Requested-With", "CampusQA").contentType("application/json")
                .content("{\"visibility\":\"SECRET\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void publicCatalogRespectsVisibilityScope() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        Cookie student = login("student", "Student@123456");
        long pubId = upload(admin, "公开校历安排测试.txt", "公开校历安排测试\n9月1日正式开学上课。", "PUBLIC");
        long offId = upload(admin, "办公教师调停课细则测试.txt", "办公教师调停课细则测试\n教师调停课需提前三个工作日审批。", "OFFICE");
        long coreId = upload(admin, "张某个人简历核心测试.txt", "张某个人简历核心测试\n身份证号与家庭住址仅限人事核对。", "CORE");

        JsonNode guestDocs = data(mvc.perform(get("/api/kb/public/documents"))
            .andExpect(status().isOk()).andReturn());
        assertThat(guestDocs).anyMatch(d -> d.get("id").asLong() == pubId);
        assertThat(guestDocs).noneMatch(d -> d.get("id").asLong() == offId);
        assertThat(guestDocs).noneMatch(d -> d.get("id").asLong() == coreId);

        JsonNode studentDocs = data(mvc.perform(get("/api/kb/public/documents").cookie(student))
            .andExpect(status().isOk()).andReturn());
        assertThat(studentDocs).anyMatch(d -> d.get("id").asLong() == pubId);
        assertThat(studentDocs).anyMatch(d -> d.get("id").asLong() == offId);
        assertThat(studentDocs).noneMatch(d -> d.get("id").asLong() == coreId);

        mvc.perform(get("/api/kb/public/documents/" + pubId + "/chunks")).andExpect(status().isOk());
        mvc.perform(get("/api/kb/public/documents/" + offId + "/chunks")).andExpect(status().isForbidden());
        mvc.perform(get("/api/kb/public/documents/" + offId + "/chunks").cookie(student)).andExpect(status().isOk());
        mvc.perform(get("/api/kb/public/documents/" + coreId + "/chunks").cookie(student)).andExpect(status().isForbidden());

        // 查阅正文后，公开资料接口应累计 viewCount 并体现在返回字段中
        JsonNode afterViewDocs = data(mvc.perform(get("/api/kb/public/documents"))
            .andExpect(status().isOk()).andReturn());
        assertThat(afterViewDocs).anySatisfy(d -> {
            if (d.get("id").asLong() == pubId) {
                assertThat(d.get("viewCount").asInt()).isGreaterThanOrEqualTo(1);
            }
        });
    }

    @Test
    void archivedOutdatedDocumentIsHiddenFromPublicAndSearchWithoutBlockingNewVersion() throws Exception {
        Cookie admin = login("admin", "Admin@123456");
        long doc2024 = upload(admin, "2024年专升本招生简章归档测试.txt",
            "2024年专升本招生简章归档测试\n2024年旧版计划招收软件工程35人。", "PUBLIC");
        long doc2026 = upload(admin, "2026年专升本招生简章归档测试.txt",
            "2026年专升本招生简章归档测试\n2026年新版计划招收软件工程60人。", "PUBLIC");

        // 归档 2024 旧版资料
        JsonNode archived = data(mvc.perform(patch("/api/kb/documents/" + doc2024 + "/archive")
                .cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content("{\"archived\":true}"))
            .andExpect(status().isOk()).andReturn());
        assertThat(archived.get("status").asText()).isEqualTo(KbDocument.ARCHIVED);

        // 游客/学生公开资料列表不再出现 2024 已归档资料，仅展示 2026 现行资料
        JsonNode publicDocs = data(mvc.perform(get("/api/kb/public/documents"))
            .andExpect(status().isOk()).andReturn());
        assertThat(publicDocs).noneMatch(d -> d.get("id").asLong() == doc2024);
        assertThat(publicDocs).anyMatch(d -> d.get("id").asLong() == doc2026);

        // 检索与问答仅命中 2026 现行版本，且不会被 CoreDataGuard 误拦截
        JsonNode searchRes = search(admin, "专升本招生简章归档测试计划招收软件工程", "PUBLIC");
        assertThat(searchRes.get("results")).noneMatch(r -> r.get("docName").asText().contains("2024年"));
        assertThat(searchRes.get("results")).anyMatch(r -> r.get("docName").asText().contains("2026年"));

        // 一键恢复检索无需重新切片，立即回到 READY
        JsonNode restored = data(mvc.perform(patch("/api/kb/documents/" + doc2024 + "/archive")
                .cookie(admin).header("X-Requested-With", "CampusQA")
                .contentType("application/json").content("{\"archived\":false}"))
            .andExpect(status().isOk()).andReturn());
        assertThat(restored.get("status").asText()).isEqualTo(KbDocument.READY);
    }
}
