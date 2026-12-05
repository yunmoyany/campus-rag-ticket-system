package com.campus.qa.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.List;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Redis 可选缓存层。
 *
 * 定位（对应任务书“Redis 做缓存与会话管理”）：
 * 1. 缓存同一模型签名下重复问题的向量，降低向量接口调用量与费用；
 * 2. 登录/注册等公开接口的限流计数，多实例部署时共享同一个窗口；
 * 3. 会话吊销标记与在线会话登记，登出在多实例下即时生效。
 *
 * 设计原则：
 * - app.redis.enabled=false（默认）时所有方法退化为 no-op，行为与引入 Redis 前完全一致；
 * - 任何 Redis 异常都只降级不抛出，并进入 30 秒退避，避免缓存故障拖慢主流程；
 * - 数据库仍是会话有效性的权威来源，Redis 只做快速通道与登记，不作为判据。
 */
@Slf4j
@Component
public class RedisCacheService {

    private static final long BACKOFF_MILLIS = 30_000;
    private static final DefaultRedisScript<Long> INCREMENT_WINDOW = new DefaultRedisScript<>(
        "local n = redis.call('INCR', KEYS[1]); " +
        "if n == 1 or redis.call('PTTL', KEYS[1]) < 0 then redis.call('PEXPIRE', KEYS[1], ARGV[1]); end; return n", Long.class);

    private final ObjectProvider<StringRedisTemplate> templates;
    private final boolean enabled;
    private final AtomicLong backoffUntil = new AtomicLong(0);

    public RedisCacheService(ObjectProvider<StringRedisTemplate> templates,
                             @Value("${app.redis.enabled:false}") boolean enabled) {
        this.templates = templates;
        this.enabled = enabled;
        if (enabled) log.info("Redis 缓存已启用");
    }

    public boolean enabled() {
        return enabled;
    }

    /** 当前是否真的可用（开启开关、模板存在、且不在退避期）。 */
    public boolean available() {
        return enabled && System.currentTimeMillis() >= backoffUntil.get()
            && templates.getIfAvailable() != null;
    }

    public Optional<String> get(String key) {
        if (!available()) return Optional.empty();
        return call(template -> Optional.ofNullable(template.opsForValue().get(key)), Optional.empty());
    }

    public void put(String key, String value, Duration ttl) {
        if (!available() || value == null) return;
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            call(template -> {
                template.opsForValue().set(key, value);
                return null;
            }, null);
            return;
        }
        call(template -> {
            template.opsForValue().set(key, value, ttl);
            return null;
        }, null);
    }

    public void delete(String key) {
        if (!available()) return;
        call(template -> {
            template.delete(key);
            return null;
        }, null);
    }

    /**
     * 固定窗口计数：首次写入时设置过期时间，返回当前窗口内计数；Redis 不可用返回 -1。
     */
    public long increment(String key, Duration window) {
        if (!available() || window == null || window.isZero() || window.isNegative()) return -1;
        Long count = call(template -> template.execute(INCREMENT_WINDOW, List.of(key),
            Long.toString(Math.max(1, window.toMillis()))), null);
        return count == null ? -1 : count;
    }

    private <T> T call(Function<StringRedisTemplate, T> action, T fallback) {
        StringRedisTemplate template = templates.getIfAvailable();
        if (template == null) return fallback;
        try {
            return action.apply(template);
        } catch (RuntimeException e) {
            backoffUntil.set(System.currentTimeMillis() + BACKOFF_MILLIS);
            log.warn("Redis 操作失败，已降级 30 秒: {}", e.getMessage());
            return fallback;
        }
    }
}
