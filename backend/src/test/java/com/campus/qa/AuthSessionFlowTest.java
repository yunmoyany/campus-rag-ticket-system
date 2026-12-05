package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.AuthService;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:auth-session-flow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/auth-session-uploads"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class AuthSessionFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SysUserMapper users;
    @Autowired AuthService auth;
    @Autowired com.campus.qa.service.AccountAuditService audit;
    @SpyBean AuthSessionMapper sessions;
    @Value("${jwt.secret}") String jwtSecret;
    static final String ORIGINAL = "Original@Test2026";
    static final String CHANGED = "Changed@Test2026";
    SysUser fixture() {
        SysUser user = new SysUser(); user.setUsername("auth_" + UUID.randomUUID().toString().replace("-", ""));
        user.setRole("STUDENT"); user.setStatus(1); user.setRealName("独立测试账号");
        user.setPassword(new BCryptPasswordEncoder().encode(ORIGINAL)); users.insert(user); return user;
    }
    Cookie login(SysUser user, String password) throws Exception {
        var response = mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA")
            .contentType("application/json").content(json.writeValueAsString(Map.of("username", user.getUsername(), "password", password))))
            .andExpect(status().isOk()).andReturn().getResponse();
        String value = response.getHeader("Set-Cookie").split(";")[0].substring(AuthService.COOKIE.length() + 1);
        return new Cookie(AuthService.COOKIE, value);
    }
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder change(Cookie cookie, String oldPassword, String newPassword) throws Exception {
        return post("/api/auth/password").cookie(cookie).header("X-Requested-With", "CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("oldPassword", oldPassword, "newPassword", newPassword)));
    }

    @Test void logoutRevokesOnlyTheCurrentSessionAndStoresNoRawToken() throws Exception {
        var user = fixture(); Cookie first = login(user, ORIGINAL), second = login(user, ORIGINAL);
        assertThat(first.getValue()).isNotEqualTo(second.getValue());
        var stored = sessions.selectList(new LambdaQueryWrapper<AuthSession>().eq(AuthSession::getUserId, user.getId()));
        assertThat(stored).hasSize(2).allSatisfy(row -> assertThat(row.getTokenHash()).hasSize(64).doesNotContain(first.getValue()));
        mvc.perform(post("/api/auth/logout").cookie(first).header("X-Requested-With", "CampusQA"))
            .andExpect(status().isOk()).andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(get("/api/auth/me").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isOk());
    }
    @Test void passwordChangeRevokesAllOwnedSessionsAndKeepsOtherUsersSignedIn() throws Exception {
        var user = fixture(); var other = fixture();
        Cookie first = login(user, ORIGINAL), second = login(user, ORIGINAL), otherCookie = login(other, ORIGINAL);
        mvc.perform(change(first, ORIGINAL, CHANGED)).andExpect(status().isOk())
            .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(get("/api/auth/me").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(otherCookie)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/login").header("X-Requested-With", "CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username", user.getUsername(), "password", ORIGINAL))))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(login(user, CHANGED))).andExpect(status().isOk());
    }
    @Test void invalidPasswordChangesLeaveTheOriginalPasswordAndSessionUsable() throws Exception {
        var user = fixture(); var cookie = login(user, ORIGINAL); String before = users.selectById(user.getId()).getPassword();
        for (var pair : List.of(List.of("wrong-old-password", CHANGED), List.of(ORIGINAL, ORIGINAL),
                List.of(ORIGINAL, "short"), List.of(ORIGINAL, "密".repeat(25)))) {
            mvc.perform(change(cookie, pair.get(0), pair.get(1))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isOk());
            assertThat(users.selectById(user.getId()).getPassword()).isEqualTo(before);
        }
    }
    @Test void staleLoginCredentialsCannotIssueANewSessionAfterPasswordChange() {
        var user = fixture(); var stale = auth.login(user.getUsername(), ORIGINAL);
        auth.changePassword(user.getId(), ORIGINAL, CHANGED);
        assertThatThrownBy(() -> auth.token(stale)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        String token = auth.token(auth.login(user.getUsername(), CHANGED));
        assertThat(auth.verify(token).getId()).isEqualTo(user.getId());
    }
    @Test void concurrentPasswordChangesCanOnlyCommitOnce() throws Exception {
        var user = fixture(); var pool = Executors.newFixedThreadPool(2); var start = new CountDownLatch(1);
        try {
            Callable<Integer> first = () -> { start.await(); try { auth.changePassword(user.getId(), ORIGINAL, "FirstChange@Test2026"); return 200; } catch (IllegalArgumentException e) { return 400; } };
            Callable<Integer> second = () -> { start.await(); try { auth.changePassword(user.getId(), ORIGINAL, "SecondChange@Test2026"); return 200; } catch (IllegalArgumentException e) { return 400; } };
            var a = pool.submit(first); var b = pool.submit(second); start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 400);
        } finally { pool.shutdownNow(); }
    }
    @Test void revocationFailureRollsBackThePasswordUpdate() throws Exception {
        var user = fixture(); Cookie cookie = login(user, ORIGINAL); String before = users.selectById(user.getId()).getPassword();
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("模拟会话撤销失败")).when(sessions).delete(any());
        assertThatThrownBy(() -> auth.changePassword(user.getId(), ORIGINAL, CHANGED)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(users.selectById(user.getId()).getPassword()).isEqualTo(before);
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isOk());
    }
    @Test void sessionsArePersistentAndDatabaseExpiryIsEnforced() throws Exception {
        var user = fixture(); var cookie = login(user, ORIGINAL);
        assertThat(new AuthService(users, sessions, jwtSecret, audit).verify(cookie.getValue()).getId()).isEqualTo(user.getId());
        var row = sessions.selectOne(new LambdaQueryWrapper<AuthSession>().eq(AuthSession::getUserId, user.getId()));
        row.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1)); sessions.updateById(row);
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        auth.cleanExpiredSessions(); assertThat(sessions.selectById(row.getTokenHash())).isNull();
    }
    @Test void disabledAccountsAndUnsupportedRolesCannotReuseExistingSessions() throws Exception {
        var user = fixture(); var cookie = login(user, ORIGINAL);
        user.setStatus(0); users.updateById(user);
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        user.setStatus(1); user.setRole("AGENT"); users.updateById(user);
        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }
}
