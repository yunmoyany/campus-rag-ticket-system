package com.campus.qa.service.rag;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.campus.qa.config.LlmProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 向量化服务
 *
 * 调用 OpenAI 兼容的 /embeddings 接口（通义 text-embedding-v3 / 本地 BGE-m3 均可）。
 *
 * 支持批量提交和单条查询的进程内缓存；实际性能及费用需通过实验测量。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingService {

    private final LlmProperties llm;
    @org.springframework.beans.factory.annotation.Value("${app.embedding.local:${app.demo:false}}")
    private boolean demo;

    /**
     * LangChain4j 向量模型：仅当 app.rag.engine=langchain4j 时由 LangChain4jConfig 注入。
     * 为空时走本类原有的 OpenAI 兼容 HTTP 实现，两种实现的模型、地址、维度完全一致，
     * 因此 signature() 不变，切换引擎不需要重建索引。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private dev.langchain4j.model.embedding.EmbeddingModel langChain4jModel;

    /** 测试缝：允许单测直接注入假的 LangChain4j 向量模型。 */
    void useLangChain4jModel(dev.langchain4j.model.embedding.EmbeddingModel model) {
        this.langChain4jModel = model;
    }

    /**
     * Redis 向量缓存（可选）：开关关闭或 Redis 不可用时自动退化为纯内存缓存。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.campus.qa.cache.RedisCacheService cacheService;

    /** 测试缝：注入 Redis 缓存服务。 */
    void useCacheService(com.campus.qa.cache.RedisCacheService service) {
        this.cacheService = service;
    }

    private static final java.time.Duration VECTOR_CACHE_TTL = java.time.Duration.ofDays(7);

    /** 按模型签名和查询文本缓存向量，限制进程内条目数量。 */
    private final Map<String, float[]> cache = new ConcurrentHashMap<>();

    /**
     * 单条文本向量化
     */
    public float[] embed(String text) {
        if (StrUtil.isBlank(text)) {
            return new float[llm.getEmbedDim()];
        }
        String key = signature() + ":" + text;
        float[] cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        // L2：Redis（跨进程、跨重启），命中即省一次向量接口调用
        float[] shared = readVectorCache(text);
        if (shared != null) {
            if (cache.size() > 2000) cache.clear();
            cache.put(key, shared);
            return shared;
        }
        List<float[]> result = embedBatch(List.of(text));
        float[] vector = result.isEmpty() ? new float[llm.getEmbedDim()] : result.get(0);
        if (cache.size() > 2000) cache.clear();
        cache.put(key, vector);
        return vector;
    }

    /**
     * 批量向量化：自动按 embedBatchSize 分组提交
     *
     * @param texts 待向量化的文本列表
     * @return 与输入顺序一致的向量列表
     */
    public List<float[]> embedBatch(List<String> texts) {
        if (demo) return texts.stream().map(this::localVector).toList();
        if (texts.isEmpty()) return List.of();
        // 先查 Redis 缓存，只把未命中的文本送去向量接口
        float[][] resolved = new float[texts.size()][];
        List<String> misses = new ArrayList<>();
        List<Integer> missIndexes = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            float[] hit = readVectorCache(texts.get(i));
            if (hit != null) {
                resolved[i] = hit;
            } else {
                misses.add(texts.get(i));
                missIndexes.add(i);
            }
        }
        if (!misses.isEmpty()) {
            List<float[]> computed = embedBatchUncached(misses);
            for (int i = 0; i < computed.size(); i++) {
                resolved[missIndexes.get(i)] = computed.get(i);
                writeVectorCache(misses.get(i), computed.get(i));
            }
        }
        List<float[]> all = new ArrayList<>(texts.size());
        for (float[] vector : resolved) {
            all.add(vector == null ? new float[llm.getEmbedDim()] : vector);
        }
        return all;
    }

    /** 不走缓存的实际向量化路径。 */
    private List<float[]> embedBatchUncached(List<String> texts) {
        if (langChain4jModel != null) return embedBatchWithLangChain4j(langChain4jModel, texts);
        if (StrUtil.isBlank(llm.getEmbedApiKey())) throw new IllegalStateException("请配置 EMBED_API_KEY");
        List<float[]> all = new ArrayList<>(texts.size());
        int batchSize = llm.getEmbedBatchSize() == null ? 10 : llm.getEmbedBatchSize();
        if (batchSize <= 0) throw new IllegalStateException("向量批量大小必须大于 0，请检查 app.llm.embed-batch-size");

        for (int i = 0; i < texts.size(); i += batchSize) {
            List<String> batch = texts.subList(i, Math.min(i + batchSize, texts.size()));
            all.addAll(doRequest(batch));
            log.debug("向量化进度: {}/{}", Math.min(i + batchSize, texts.size()), texts.size());
        }
        return all;
    }

    // ---------------- Redis 向量缓存（L2） ----------------

    private String vectorCacheKey(String text) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "emb:" + signature() + ":" + java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private float[] readVectorCache(String text) {
        if (demo || cacheService == null || !cacheService.enabled()) return null;
        var value = cacheService.get(vectorCacheKey(text));
        if (value.isEmpty()) return null;
        return decodeVector(value.get());
    }

    private void writeVectorCache(String text, float[] vector) {
        if (demo || cacheService == null || !cacheService.enabled() || vector == null) return;
        cacheService.put(vectorCacheKey(text), encodeVector(vector), VECTOR_CACHE_TTL);
    }

    /** 用 Base64 保存原始 float 位模式，避免 JSON 四舍五入带来的相似度漂移。 */
    private String encodeVector(float[] vector) {
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(vector.length * 4);
        buffer.asFloatBuffer().put(vector);
        return java.util.Base64.getEncoder().encodeToString(buffer.array());
    }

    private float[] decodeVector(String encoded) {
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(encoded);
            if (bytes.length != llm.getEmbedDim() * 4) return null;
            float[] vector = new float[llm.getEmbedDim()];
            java.nio.ByteBuffer.wrap(bytes).asFloatBuffer().get(vector);
            return vector;
        } catch (RuntimeException e) {
            log.debug("Redis 向量缓存解析失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * LangChain4j 向量化路径：与 doRequest 等价，但由框架的 EmbeddingModel 负责 HTTP 与重试。
     *
     * 维度、数量、非有限值校验与原有实现保持一致，保证两种引擎产出的向量可混用。
     */
    private List<float[]> embedBatchWithLangChain4j(dev.langchain4j.model.embedding.EmbeddingModel model,
                                                    List<String> texts) {
        int batchSize = llm.getEmbedBatchSize() == null ? 10 : llm.getEmbedBatchSize();
        if (batchSize <= 0) throw new IllegalStateException("向量批量大小必须大于 0，请检查 app.llm.embed-batch-size");
        List<float[]> all = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i += batchSize) {
            List<String> batch = texts.subList(i, Math.min(i + batchSize, texts.size()));
            List<dev.langchain4j.data.segment.TextSegment> segments =
                batch.stream().map(dev.langchain4j.data.segment.TextSegment::from).toList();
            List<dev.langchain4j.data.embedding.Embedding> embeddings;
            try {
                var response = model.embedAll(segments);
                embeddings = response == null ? null : response.content();
            } catch (RuntimeException e) {
                log.warn("LangChain4j 向量调用失败: {}", e.getMessage());
                throw new ModelServiceException("向量接口连接或响应异常，请检查网络和模型配置");
            }
            if (embeddings == null || embeddings.isEmpty()) throw new ModelServiceException("向量接口没有返回向量");
            if (embeddings.size() != batch.size()) throw new ModelServiceException("向量数量与请求不一致");
            for (var embedding : embeddings) {
                float[] vector = embedding.vector();
                if (vector == null || vector.length != llm.getEmbedDim())
                    throw new ModelServiceException("向量索引或维度不匹配，请检查 EMBED_DIM");
                for (float value : vector) if (!Float.isFinite(value))
                    throw new ModelServiceException("向量包含非有限数值");
                all.add(vector);
            }
            log.debug("LangChain4j 向量化进度: {}/{}", Math.min(i + batchSize, texts.size()), texts.size());
        }
        return all;
    }

    /**
     * 真正发 HTTP 请求
     */
    private List<float[]> doRequest(List<String> batch) {
        JSONObject body = new JSONObject()
                .set("model", llm.getEmbedModel())
                .set("input", batch)
                .set("encoding_format", "float");
        if (llm.isSendEmbeddingDimensions()) body.set("dimensions", llm.getEmbedDim());

        try (HttpResponse response = HttpRequest.post(llm.embedUrl())
                .setProxy(llm.proxyFor(llm.embedUrl()))
                .header("Authorization", "Bearer " + llm.getEmbedApiKey())
                .header("Content-Type", "application/json")
                .body(body.toString())
                .timeout(llm.getTimeoutMs())
                .execute()) {

            String respBody = response.body();
            if (!response.isOk()) {
                throw ModelServiceException.http("向量", response.getStatus());
            }
            return parseEmbeddingResponse(respBody, batch.size());

        } catch (Exception e) {
            if (e instanceof ModelServiceException mse) throw mse;
            if (e instanceof IllegalStateException) throw e;
            log.warn("向量请求失败: {} - {}", e.getClass().getName(), e.getMessage());
            throw new ModelServiceException("向量接口连接或响应异常，请检查网络和模型配置");
        }
    }

    /**
     * 解析 OpenAI 兼容格式的响应：
     * {"data":[{"embedding":[...],"index":0}, ...], "usage":{...}}
     */
    private List<float[]> parseEmbeddingResponse(String respBody, int expectCount) {
        JSONObject json = JSONUtil.parseObj(respBody);
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            throw new ModelServiceException("向量接口没有返回向量");
        }

        // 按 index 排序，保证顺序与输入一致
        List<JSONObject> items = new ArrayList<>();
        for (int i = 0; i < data.size(); i++) {
            items.add(data.getJSONObject(i));
        }
        items.sort((a, b) -> Integer.compare(a.getInt("index", 0), b.getInt("index", 0)));

        List<float[]> vectors = new ArrayList<>(items.size());
        for (JSONObject item : items) {
            JSONArray arr = item.getJSONArray("embedding");
            float[] v = new float[arr.size()];
            for (int i = 0; i < arr.size(); i++) {
                v[i] = arr.getFloat(i);
            }
            vectors.add(v);
        }
        if (vectors.size() != expectCount) {
            throw new ModelServiceException("向量数量与请求不一致");
        }
        for (int i = 0; i < vectors.size(); i++) {
            if (items.get(i).getInt("index", -1) != i || vectors.get(i).length != llm.getEmbedDim())
                throw new ModelServiceException("向量索引或维度不匹配，请检查 EMBED_DIM");
            for (float value : vectors.get(i)) if (!Float.isFinite(value))
                throw new ModelServiceException("向量包含非有限数值");
        }
        return vectors;
    }

    public String signature() {
        String source = demo ? "demo-hash2-v1:" + llm.getEmbedDim() :
            llm.embedUrl() + ":" + llm.getEmbedModel() + ":" + llm.getEmbedDim();
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(source.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // Offline demonstration only: hashed lexical bigrams, not a semantic embedding model.
    private float[] localVector(String text) {
        float[] vector = new float[llm.getEmbedDim()];
        String clean = text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        for (int i = 0; i + 1 < clean.length(); i++) {
            String term = clean.substring(i, i + 2);
            if (java.util.Set.of("怎么", "如何", "请问", "什么", "可以", "需要", "一下").contains(term)) continue;
            vector[Math.floorMod(term.hashCode(), vector.length)] += 1f;
        }
        return vector;
    }

    // ---------------------------------------------------------------
    // 向量与 JSON 文本的互转（落库用）
    // ---------------------------------------------------------------

    /**
     * float[] -> JSON 数组字符串，存 kb_chunk.embedding
     */
    public String toJson(float[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 10);
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            // 保留 6 位小数，控制向量文本长度。
            sb.append(Math.round(vector[i] * 1_000_000) / 1_000_000.0);
        }
        sb.append(']');
        return sb.toString();
    }

    /**
     * JSON 数组字符串 -> float[]
     */
    public float[] fromJson(String json) {
        if (StrUtil.isBlank(json)) {
            return new float[0];
        }
        JSONArray arr = JSONUtil.parseArray(json);
        float[] v = new float[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            v[i] = arr.getFloat(i);
        }
        return v;
    }

}
