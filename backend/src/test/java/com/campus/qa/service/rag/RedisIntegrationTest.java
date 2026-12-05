package com.campus.qa.service.rag;

import com.campus.qa.auth.AuthService;
import com.campus.qa.cache.RedisCacheService;
import com.campus.qa.config.LlmProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 需要真实 Redis 的集成验证：REDIS_TEST=true 且本机 6379 有 Redis 时执行，否则跳过。
 *
 * 验证点：缓存读写、限流计数、登出吊销标记，以及"向量缓存在进程之间复用"。
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:redis-it;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.redis.enabled=true",
    "app.llm.embed-api-key=redis-it-key",
    "app.upload-dir=./target/redis-it-uploads"
})
@EnabledIfEnvironmentVariable(named = "REDIS_TEST", matches = "true")
class RedisIntegrationTest {

    @Autowired RedisCacheService cache;
    @Autowired AuthService auth;

    private LlmProperties llm() {
        LlmProperties props = new LlmProperties();
        props.setEmbedBaseUrl("https://example.test/v1");
        props.setEmbedModel("text-embedding-v4");
        props.setEmbedDim(4);
        props.setEmbedApiKey("redis-it-key");
        props.setEmbedBatchSize(10);
        return props;
    }

    @Test
    void putGetDeleteRoundTrip() {
        assertThat(cache.available()).isTrue();
        String key = "it:roundtrip:" + System.nanoTime();
        assertThat(cache.get(key)).isEmpty();
        cache.put(key, "hello", Duration.ofSeconds(30));
        assertThat(cache.get(key)).contains("hello");
        cache.delete(key);
        assertThat(cache.get(key)).isEmpty();
    }

    @Test
    void incrementSharesOneWindow() {
        String key = "it:counter:" + System.nanoTime();
        assertThat(cache.increment(key, Duration.ofMinutes(1))).isEqualTo(1);
        assertThat(cache.increment(key, Duration.ofMinutes(1))).isEqualTo(2);
        assertThat(cache.get(key)).contains("2");
    }

    @Test
    void logoutWritesRevokedMarker() throws Exception {
        String token = "it-token-" + System.nanoTime();
        auth.logout(token);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(token.getBytes(StandardCharsets.UTF_8)));
        assertThat(cache.get("sess:revoked:" + hash)).contains("1");
    }

    @Test
    void vectorCacheIsReusedByAnotherServiceInstance() {
        // 第一个实例：未命中缓存，调用模型
        var first = new EmbeddingService(llm());
        var firstModel = new LangChain4jRagUnitTest.FakeEmbeddingModel(4, text -> new float[]{1, 2, 3, 4});
        first.useLangChain4jModel(firstModel);
        first.useCacheService(cache);
        first.embedBatch(List.of("redis 缓存复用验证问题"));

        // 第二个实例（模拟另一进程）：应直接命中 Redis，不再调用模型
        var second = new EmbeddingService(llm());
        var secondModel = new LangChain4jRagUnitTest.FakeEmbeddingModel(4, text -> {
            throw new AssertionError("命中 Redis 缓存后不应再调用向量模型");
        });
        second.useLangChain4jModel(secondModel);
        second.useCacheService(cache);

        assertThat(second.embed("redis 缓存复用验证问题")).containsExactly(1f, 2f, 3f, 4f);
    }
}
