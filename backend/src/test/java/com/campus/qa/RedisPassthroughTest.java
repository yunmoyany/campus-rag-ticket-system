package com.campus.qa;

import com.campus.qa.auth.AuthService;
import com.campus.qa.auth.PublicAuthLimiter;
import com.campus.qa.cache.RedisCacheService;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.AuthSession;
import com.campus.qa.mapper.AuthSessionMapper;
import com.campus.qa.mapper.SysUserMapper;
import com.campus.qa.service.AccountAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Redis 关闭或不可用时，缓存、限流与会话流程必须与引入 Redis 前完全一致。
 */
class RedisPassthroughTest {

    private static RedisCacheService cache(boolean enabled) {
        return new RedisCacheService(new StaticListableBeanFactory().getBeanProvider(StringRedisTemplate.class), enabled);
    }

    @Test
    void disabledCacheIsNoOp() {
        var service = cache(false);
        assertThat(service.enabled()).isFalse();
        assertThat(service.available()).isFalse();
        assertThat(service.get("k")).isEmpty();
        assertThat(service.increment("k", Duration.ofMinutes(10))).isEqualTo(-1);
        service.put("k", "v", Duration.ofMinutes(1));   // 不应抛异常
        service.delete("k");
    }

    @Test
    void enabledCacheWithoutServerDegradesInsteadOfFailing() {
        var service = cache(true);
        assertThat(service.enabled()).isTrue();
        assertThat(service.available()).isFalse();
        assertThat(service.get("k")).isEmpty();
        assertThat(service.increment("k", Duration.ofMinutes(10))).isEqualTo(-1);
        service.put("k", "v", null);
    }

    @Test
    void limiterFallsBackToInMemoryWindowWithoutRedis() {
        var limiter = new PublicAuthLimiter();
        for (int i = 0; i < 20; i++) limiter.check("login", "127.0.0.1");
        assertThatThrownBy(() -> limiter.check("login", "127.0.0.1"))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("频繁");
        limiter.check("login", "127.0.0.2"); // 另一个来源不受影响
    }

    @Test
    void limiterFallsBackWhenRedisFlagOnButServerAbsent() throws Exception {
        var limiter = new PublicAuthLimiter();
        setField(limiter, "redis", cache(true));
        for (int i = 0; i < 20; i++) limiter.check("register", "10.0.0.1");
        assertThatThrownBy(() -> limiter.check("register", "10.0.0.1")).isInstanceOf(ApiException.class);
    }

    @Test
    void logoutStillInvalidatesSessionWhenRedisIsOff() throws Exception {
        SysUserMapper users = mock(SysUserMapper.class);
        AuthSessionMapper sessions = mock(AuthSessionMapper.class);
        var audit = mock(AccountAuditService.class);
        var auth = new AuthService(users, sessions, "redis-test-secret-is-at-least-thirty-two-bytes", audit);

        var session = new AuthSession();
        session.setTokenHash("hash");
        session.setUserId(1L);
        session.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusHours(1));
        var stored = new java.util.concurrent.atomic.AtomicReference<AuthSession>(session);
        when(sessions.selectById(anyString())).thenAnswer(invocation -> stored.get());
        org.mockito.Mockito.doAnswer(invocation -> {
            stored.set(null);   // 模拟数据库删除
            return 1;
        }).when(sessions).deleteById(anyString());

        var user = new com.campus.qa.entity.SysUser();
        user.setId(1L);
        user.setRole("STUDENT");
        user.setStatus(1);
        when(users.selectById(1L)).thenReturn(user);

        var token = "any-token";
        auth.logout(token);
        assertThatThrownBy(() -> auth.verify(token)).isInstanceOf(ApiException.class);
    }

    @Test
    void revokedFastPathOnlyAppliesWhenCacheEnabled() {
        // 开启但服务不可用时，available() 为 false，verify 必须继续以数据库为准
        var service = cache(true);
        assertThat(service.get("sess:revoked:hash")).isEmpty();
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
