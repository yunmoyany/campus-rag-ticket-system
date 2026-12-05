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

/** 开关关闭后，游客通道整体不可用，系统回到“全站必须登录”的形态。 */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:guest-disabled-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/guest-test-uploads",
    "app.guest.chat-enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class GuestChatDisabledTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void guestEndpointsAreClosedByConfiguration() throws Exception {
        mvc.perform(get("/api/public/chat/knowledge-status"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.msg").value("游客问答未开放，请登录后使用"));
        mvc.perform(post("/api/public/chat/ask").header("X-Requested-With","CampusQA")
            .contentType("application/json").content(json.writeValueAsString(java.util.Map.of("question","图书馆开放时间"))))
            .andExpect(status().isForbidden());
    }
}
