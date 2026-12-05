package com.campus.qa.service.rag;

import com.campus.qa.cache.RedisCacheService;
import com.campus.qa.config.LlmProperties;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Redis L2 向量缓存：命中跳过模型调用，脏数据自动回退。 */
class RedisEmbeddingCacheTest {

    private LlmProperties llm() {
        LlmProperties props = new LlmProperties();
        props.setEmbedBaseUrl("https://example.test/v1");
        props.setEmbedModel("text-embedding-v4");
        props.setEmbedDim(2);
        props.setEmbedApiKey("test-key");
        props.setEmbedBatchSize(10);
        return props;
    }

    private String encode(float... values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4);
        buffer.asFloatBuffer().put(values);
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    @Test
    void redisHitSkipsModelCall() {
        var service = new EmbeddingService(llm());
        var fake = new LangChain4jRagUnitTest.FakeEmbeddingModel(2, text -> new float[]{9, 9});
        service.useLangChain4jModel(fake);

        var cache = mock(RedisCacheService.class);
        when(cache.enabled()).thenReturn(true);
        when(cache.get(anyString())).thenReturn(Optional.of(encode(1f, 2f)));
        service.useCacheService(cache);

        assertThat(service.embed("图书馆开放时间")).containsExactly(1f, 2f);
        assertThat(fake.calls).isZero();
    }

    @Test
    void malformedCacheValueFallsBackToModel() {
        var service = new EmbeddingService(llm());
        var fake = new LangChain4jRagUnitTest.FakeEmbeddingModel(2, text -> new float[]{3, 4});
        service.useLangChain4jModel(fake);

        var cache = mock(RedisCacheService.class);
        when(cache.enabled()).thenReturn(true);
        when(cache.get(anyString())).thenReturn(Optional.of("not-a-vector"));
        service.useCacheService(cache);

        assertThat(service.embed("校园卡补办")).containsExactly(3f, 4f);
        assertThat(fake.calls).isEqualTo(1);
    }

    @Test
    void computedVectorIsWrittenBackWithTtl() {
        var service = new EmbeddingService(llm());
        var fake = new LangChain4jRagUnitTest.FakeEmbeddingModel(2, text -> new float[]{5, 6});
        service.useLangChain4jModel(fake);

        var cache = mock(RedisCacheService.class);
        when(cache.enabled()).thenReturn(true);
        when(cache.get(anyString())).thenReturn(Optional.empty());
        service.useCacheService(cache);

        assertThat(service.embedBatch(List.of("缴费流程"))).hasSize(1);
        verify(cache).put(anyString(), eq(encode(5f, 6f)), any());
    }

    @Test
    void disabledCacheNeverTouchesRedis() {
        var service = new EmbeddingService(llm());
        var fake = new LangChain4jRagUnitTest.FakeEmbeddingModel(2, text -> new float[]{7, 8});
        service.useLangChain4jModel(fake);

        var cache = mock(RedisCacheService.class);
        when(cache.enabled()).thenReturn(false);
        service.useCacheService(cache);

        assertThat(service.embedBatch(List.of("宿舍报修"))).hasSize(1);
        verify(cache, never()).get(anyString());
        verify(cache, never()).put(anyString(), anyString(), any());
    }
}
