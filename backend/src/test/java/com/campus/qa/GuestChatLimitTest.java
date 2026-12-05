package com.campus.qa;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 游客问答按来源限次，避免公开接口被批量刷模型调用。 */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:guest-limit-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/guest-test-uploads",
    "app.guest.window-limit=2"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class GuestChatLimitTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void guestQuestionsAreCappedPerSourceAddress() throws Exception {
        String body = json.writeValueAsString(java.util.Map.of("question","图书馆开放时间是什么时候？"));
        mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(body))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.msg").value("操作过于频繁，请10分钟后重试"));
    }
}
