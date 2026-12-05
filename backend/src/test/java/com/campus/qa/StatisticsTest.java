package com.campus.qa;

import com.campus.qa.auth.AuthService;
import com.campus.qa.entity.SysUser;
import com.campus.qa.mapper.SysUserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.time.LocalDateTime;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:statistics;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "app.upload-dir=./target/statistics-uploads"})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class StatisticsTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired AuthService auth;
    @Autowired SysUserMapper users;
    Cookie cookie(String username, String password) { return new Cookie(AuthService.COOKIE, auth.token(auth.login(username, password))); }
    @Test @org.springframework.transaction.annotation.Transactional
    void resolutionTimePlacesBoundariesIntoExactlyOneBucket() throws Exception {
        SysUser student = users.selectList(null).stream().filter(u -> "student".equals(u.getUsername())).findFirst().orElseThrow();
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
        long[] durations = {0, 3599, 3600, 10799, 10800, 28799, 28800, 86399, 86400};
        for (int i = 0; i < durations.length; i++) {
            db.update("INSERT INTO ticket(ticket_no, user_id, title, status, create_time, finish_time) VALUES (?, ?, 'test', 'RESOLVED', ?, ?)",
                "BOUNDARY-" + i, student.getId(), start, start.plusSeconds(durations[i]));
        }
        db.update("INSERT INTO ticket(ticket_no, user_id, title, status, create_time, finish_time) VALUES ('BOUNDARY-invalid', ?, 'test', 'RESOLVED', ?, ?)", student.getId(), start, start.minusSeconds(1));
        mvc.perform(get("/api/admin/statistics").cookie(cookie("admin", "Admin@123456"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.resolutionTime.sampleCount").value(9))
            .andExpect(jsonPath("$.data.resolutionTime.distribution.length()").value(5))
            .andExpect(jsonPath("$.data.resolutionTime.distribution[0].count").value(2))
            .andExpect(jsonPath("$.data.resolutionTime.distribution[1].count").value(2))
            .andExpect(jsonPath("$.data.resolutionTime.distribution[2].count").value(2))
            .andExpect(jsonPath("$.data.resolutionTime.distribution[3].count").value(2))
            .andExpect(jsonPath("$.data.resolutionTime.distribution[4].count").value(1));
    }
    @Test void statisticsAreAdminOnlyAndCountRealData() throws Exception {
        mvc.perform(get("/api/admin/statistics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/statistics").cookie(cookie("student", "Student@123456"))).andExpect(status().isForbidden());
        Cookie admin = cookie("admin", "Admin@123456");
        mvc.perform(get("/api/admin/statistics").cookie(admin).param("days", "9")).andExpect(status().isBadRequest());
        SysUser student = users.selectList(null).stream().filter(u -> "student".equals(u.getUsername())).findFirst().orElseThrow();
        db.update("INSERT INTO chat_session(user_id, title, create_time, update_time) VALUES (?, 'test', ?, ?)", student.getId(), LocalDateTime.now(), LocalDateTime.now());
        Long session = db.queryForObject("SELECT MAX(id) FROM chat_session", Long.class);
        db.update("INSERT INTO chat_message(session_id, role, content, feedback, create_time) VALUES (?, 'user', 'question', 0, ?)", session, LocalDateTime.now());
        db.update("INSERT INTO chat_message(session_id, role, content, feedback, create_time) VALUES (?, 'assistant', 'answer', 1, ?)", session, LocalDateTime.now());
        db.update("INSERT INTO ticket(ticket_no, user_id, title, category, status, create_time) VALUES ('STAT-1', ?, 'test', '教务', 'PENDING', ?)", student.getId(), LocalDateTime.now());
        mvc.perform(get("/api/admin/statistics").cookie(admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totals.questions").value(1)).andExpect(jsonPath("$.data.totals.tickets").value(1))
            .andExpect(jsonPath("$.data.totals.pending").value(1)).andExpect(jsonPath("$.data.trend.length()").value(7))
            .andExpect(jsonPath("$.data.trend[6].questions").value(1)).andExpect(jsonPath("$.data.trend[6].tickets").value(1))
            .andExpect(jsonPath("$.data.categories[0].name").value("教务")).andExpect(jsonPath("$.data.feedback[0].count").value(1));
        mvc.perform(get("/api/admin/statistics").cookie(admin).param("days", "30")).andExpect(status().isOk()).andExpect(jsonPath("$.data.trend.length()").value(30));
    }
}
