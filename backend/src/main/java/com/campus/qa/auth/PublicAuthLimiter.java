package com.campus.qa.auth;
import com.campus.qa.cache.RedisCacheService;
import com.campus.qa.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.*;
/** Single-instance abuse guard, keyed by the direct peer, never untrusted forwarded headers. */
@Component
public class PublicAuthLimiter {
    /** 工具与软件要求里的 Redis 用于跨实例共享限流窗口；未启用时退回单机内存窗口。 */
    @Autowired(required = false)
    private RedisCacheService redis;

    private record Window(long started, int count) {}
    private final Map<String,Window> windows = new HashMap<>();

    public synchronized void check(String action, String peer) { check(action, peer, 20); }

    /** 同一个10分钟窗口，按调用方给出的上限计数（游客问答等公开接口使用自己的配额）。 */
    public synchronized void check(String action, String peer, int limit) {
        if (limit < 1) throw new ApiException(429, "操作过于频繁，请10分钟后重试");
        if (redis != null && redis.enabled()) {
            long count = redis.increment("rate:" + action + ":" + peer, Duration.ofMinutes(10));
            if (count >= 0) {
                if (count > limit) throw new ApiException(429, "操作过于频繁，请10分钟后重试");
                return;
            }
        }
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().started() >= 600_000);
        String key = action + ":" + peer;
        Window current = windows.get(key);
        if ((current != null && current.count() >= limit) || (current == null && windows.size() >= 10_000))
            throw new ApiException(429, "操作过于频繁，请10分钟后重试");
        windows.put(key, new Window(current == null ? now : current.started(), current == null ? 1 : current.count()+1));
    }
}
