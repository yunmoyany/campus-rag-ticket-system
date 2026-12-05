package com.campus.qa;

import com.campus.qa.mapper.ChatSessionMapper;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 游客只读通道：能问、能看引用，但回答不落库；工单与历史仍然必须登录。
 */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:guest-chat-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/guest-test-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class GuestChatTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ChatSessionMapper sessions;

    private JsonNode data(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }

    @Test void guestCanReadCoverageAndAskWithoutLogin() throws Exception {
        JsonNode coverage = data(mvc.perform(get("/api/public/chat/knowledge-status"))
            .andExpect(status().isOk()).andReturn());
        assertThat(coverage.get("guest").asBoolean()).isTrue();
        assertThat(coverage.has("documents")).isTrue();

        long before = sessions.selectCount(null);
        JsonNode answer = data(mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(json.writeValueAsString(java.util.Map.of("question","图书馆开放时间是什么时候？"))))
            .andExpect(status().isOk()).andReturn());
        assertThat(answer.get("answer").asText()).isNotBlank();
        assertThat(answer.get("guest").asBoolean()).isTrue();
        // 游客回答不落库：没有会话、没有消息，也就无法凭它提交工单。
        assertThat(answer.get("persisted").asBoolean()).isFalse();
        assertThat(answer.get("messageId").isNull()).isTrue();
        assertThat(answer.has("references")).isTrue();
        assertThat(sessions.selectCount(null)).isEqualTo(before);
    }

    @Test void guestStillCannotReachTicketingOrAdminApis() throws Exception {
        mvc.perform(get("/api/ticket")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/chat/knowledge-status")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"question\":\"图书馆开放时间\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/ticket").header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"title\":\"游客工单\",\"content\":\"不应创建\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content("{\"question\":\"\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test void publicPostWithoutCsrfHeaderIsRejected() throws Exception {
        // 开放游客不等于取消 CSRF 防线：POST 仍必须带 X-Requested-With。
        mvc.perform(post("/api/public/chat/ask").contentType("application/json")
            .content("{\"question\":\"图书馆开放时间\"}")).andExpect(status().isForbidden());
    }
}
