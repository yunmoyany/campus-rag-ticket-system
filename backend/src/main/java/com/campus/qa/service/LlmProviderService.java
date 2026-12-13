package com.campus.qa.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.config.LlmProperties;
import com.campus.qa.entity.LlmProvider;
import com.campus.qa.mapper.LlmProviderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 多模型供应商与自定义 OpenAI 兼容 API 管理服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmProviderService {

    public static final String DEFAULT_COMPLETIONS_PATH = "/v1/chat/completions";

    private final LlmProviderMapper mapper;
    private final ApiKeyCryptoService crypto;
    private final LlmProperties llmProperties;

    @Value("${app.demo:false}")
    private boolean demo;

    public record SaveRequest(
            String name,
            String providerType,
            String baseUrl,
            String completionsPath,
            String apiKey,
            Boolean clearApiKey,
            List<String> models,
            String defaultModel,
            Boolean isDefault,
            Boolean enabled
    ) {}

    public record ProviderView(
            Long id,
            String name,
            String providerType,
            String baseUrl,
            String completionsPath,
            String apiKeyMask,
            boolean hasApiKey,
            List<String> models,
            String defaultModel,
            boolean isDefault,
            boolean enabled,
            LocalDateTime createTime,
            LocalDateTime updateTime
    ) {}

    public record ResolvedTarget(
            Long providerId,
            String providerName,
            String providerType,
            String completionsUrl,
            String apiKey,
            String model
    ) {}

    public List<ProviderPresetCatalog.ProviderPreset> listPresets() {
        return ProviderPresetCatalog.presets();
    }

    public List<ProviderView> listAll() {
        List<LlmProvider> rows = mapper.selectList(
                new LambdaQueryWrapper<LlmProvider>()
                        .orderByDesc(LlmProvider::getIsDefault)
                        .orderByDesc(LlmProvider::getEnabled)
                        .orderByAsc(LlmProvider::getId)
        );
        return rows.stream().map(this::toView).toList();
    }

    @Transactional
    public ProviderView create(SaveRequest req) {
        String name = requireName(req.name());
        String providerType = normalizeProviderType(req.providerType());
        String baseUrl = normalizeAndValidateBaseUrl(req.baseUrl());
        String completionsPath = normalizeCompletionsPath(req.completionsPath());
        List<String> models = normalizeModels(req.models(), req.defaultModel());
        String defaultModel = resolveDefaultModel(req.defaultModel(), models);
        boolean enabled = req.enabled() == null || req.enabled();

        boolean hasExistingDefault = mapper.selectCount(
                new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getEnabled, 1)
                        .eq(LlmProvider::getIsDefault, 1)
        ) > 0;
        boolean makeDefault = enabled && (Boolean.TRUE.equals(req.isDefault()) || !hasExistingDefault);

        if (makeDefault) {
            clearDefaultFlag();
        }

        LlmProvider entity = new LlmProvider();
        entity.setName(name);
        entity.setProviderType(providerType);
        entity.setBaseUrl(baseUrl);
        entity.setCompletionsPath(completionsPath);
        if (StrUtil.isNotBlank(req.apiKey())) {
            String trimmedKey = req.apiKey().trim();
            entity.setApiKeyEncrypted(crypto.encrypt(trimmedKey));
            entity.setApiKeyMask(crypto.mask(trimmedKey));
        } else {
            entity.setApiKeyEncrypted(null);
            entity.setApiKeyMask("");
        }
        entity.setModelsJson(JSONUtil.toJsonStr(models));
        entity.setDefaultModel(defaultModel);
        entity.setIsDefault(makeDefault ? 1 : 0);
        entity.setEnabled(enabled ? 1 : 0);
        LocalDateTime now = LocalDateTime.now();
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        mapper.insert(entity);
        return toView(entity);
    }

    @Transactional
    public ProviderView update(Long id, SaveRequest req) {
        LlmProvider existing = mapper.selectById(id);
        if (existing == null) {
            throw new ApiException(404, "供应商不存在");
        }

        if (req.name() != null) {
            existing.setName(requireName(req.name()));
        }
        if (req.providerType() != null) {
            existing.setProviderType(normalizeProviderType(req.providerType()));
        }
        if (req.baseUrl() != null) {
            existing.setBaseUrl(normalizeAndValidateBaseUrl(req.baseUrl()));
        }
        if (req.completionsPath() != null) {
            existing.setCompletionsPath(normalizeCompletionsPath(req.completionsPath()));
        }

        // 编辑时 API Key 留空保持原密钥不变；仅当显式填写新密钥或 clearApiKey=true 时更新
        if (StrUtil.isNotBlank(req.apiKey())) {
            String trimmedKey = req.apiKey().trim();
            existing.setApiKeyEncrypted(crypto.encrypt(trimmedKey));
            existing.setApiKeyMask(crypto.mask(trimmedKey));
        } else if (Boolean.TRUE.equals(req.clearApiKey())) {
            existing.setApiKeyEncrypted(null);
            existing.setApiKeyMask("");
        }

        if (req.models() != null || req.defaultModel() != null) {
            List<String> sourceModels = req.models() != null ? req.models() : parseModels(existing.getModelsJson());
            String requestedDefault = req.defaultModel() != null ? req.defaultModel() : existing.getDefaultModel();
            List<String> models = normalizeModels(sourceModels, requestedDefault);
            existing.setModelsJson(JSONUtil.toJsonStr(models));
            existing.setDefaultModel(resolveDefaultModel(requestedDefault, models));
        }

        boolean wasDefault = Integer.valueOf(1).equals(existing.getIsDefault());
        boolean nextEnabled = req.enabled() != null ? req.enabled() : Integer.valueOf(1).equals(existing.getEnabled());
        existing.setEnabled(nextEnabled ? 1 : 0);

        if (!nextEnabled) {
            existing.setIsDefault(0);
        } else if (Boolean.TRUE.equals(req.isDefault())) {
            clearDefaultFlag();
            existing.setIsDefault(1);
        } else if (Boolean.FALSE.equals(req.isDefault())) {
            existing.setIsDefault(0);
        }

        existing.setUpdateTime(LocalDateTime.now());
        mapper.updateById(existing);

        if (wasDefault && !Integer.valueOf(1).equals(existing.getIsDefault())) {
            ensureAnyEnabledDefault();
        }
        return toView(mapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        LlmProvider existing = mapper.selectById(id);
        if (existing == null) {
            throw new ApiException(404, "供应商不存在");
        }
        boolean wasDefault = Integer.valueOf(1).equals(existing.getIsDefault());
        mapper.deleteById(id);
        if (wasDefault) {
            ensureAnyEnabledDefault();
        }
    }

    @Transactional
    public ProviderView setDefault(Long id) {
        LlmProvider existing = mapper.selectById(id);
        if (existing == null) {
            throw new ApiException(404, "供应商不存在");
        }
        if (!Integer.valueOf(1).equals(existing.getEnabled())) {
            throw new ApiException(400, "请先启用该供应商，再设为默认");
        }
        clearDefaultFlag();
        existing.setIsDefault(1);
        existing.setUpdateTime(LocalDateTime.now());
        mapper.updateById(existing);
        return toView(existing);
    }

    /**
     * 服务端代理探测 /v1/models 或 /models，返回排序后的模型 ID 列表。
     * 兼容不支持 /models 接口的供应商，返回清晰提示供用户手动输入。
     */
    public Map<String, Object> fetchModels(String baseUrl, String rawApiKey, Long providerId) {
        String normalizedBase = normalizeAndValidateBaseUrl(baseUrl);
        String effectiveKey = StrUtil.isNotBlank(rawApiKey) ? rawApiKey.trim() : "";
        if (effectiveKey.isEmpty() && providerId != null) {
            LlmProvider saved = mapper.selectById(providerId);
            if (saved != null && StrUtil.isNotBlank(saved.getApiKeyEncrypted())) {
                effectiveKey = crypto.decrypt(saved.getApiKeyEncrypted());
            }
        }

        List<String> candidates = buildModelsEndpoints(normalizedBase);
        String lastFailure = null;
        int lastStatus = 0;

        for (String endpoint : candidates) {
            try {
                HttpRequest req = HttpRequest.get(endpoint)
                        .setProxy(llmProperties.proxyFor(endpoint))
                        .header("Accept", "application/json")
                        .timeout(15000);
                if (StrUtil.isNotBlank(effectiveKey)) {
                    req.header("Authorization", "Bearer " + effectiveKey);
                }
                try (HttpResponse resp = req.execute()) {
                    lastStatus = resp.getStatus();
                    if (resp.isOk()) {
                        List<String> extracted = extractModelIds(resp.body());
                        if (!extracted.isEmpty()) {
                            Map<String, Object> out = new LinkedHashMap<>();
                            out.put("supported", true);
                            out.put("models", extracted);
                            out.put("count", extracted.size());
                            out.put("endpoint", endpoint);
                            out.put("message", "已从 " + endpoint + " 拉取到 " + extracted.size() + " 个模型");
                            return out;
                        }
                        lastFailure = "接口返回成功但未包含模型列表，请手动输入模型 ID";
                    } else if (lastStatus == 401 || lastStatus == 403) {
                        Map<String, Object> out = new LinkedHashMap<>();
                        out.put("supported", false);
                        out.put("models", List.of());
                        out.put("count", 0);
                        out.put("endpoint", endpoint);
                        out.put("message", "鉴权失败（HTTP " + lastStatus + "），请检查 API Key 是否有效，或手动添加模型 ID");
                        return out;
                    } else if (lastStatus == 404 || lastStatus == 405) {
                        lastFailure = "该供应商暂不支持 /models 自动拉取接口，请在下方输入框手动添加模型 ID";
                    } else {
                        lastFailure = "拉取模型列表失败（HTTP " + lastStatus + "），请检查地址或在下方手动输入模型 ID";
                    }
                }
            } catch (Exception e) {
                log.debug("探测模型列表失败 endpoint={}: {}", endpoint, e.getMessage());
                lastFailure = "无法连接到 " + endpoint + "，请检查 Base URL 与网络连通性，或手动输入模型 ID";
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("supported", false);
        out.put("models", List.of());
        out.put("count", 0);
        out.put("endpoint", candidates.get(candidates.size() - 1));
        out.put("message", lastFailure != null ? lastFailure : "该供应商不支持自动拉取 /models，请手动输入模型 ID");
        return out;
    }

    /**
     * 使用最小 max_tokens 发送真实探活请求，返回模型名与真实响应耗时（ms）。
     */
    public Map<String, Object> testProvider(Long id, String modelOverride) {
        LlmProvider provider = mapper.selectById(id);
        if (provider == null) {
            throw new ApiException(404, "供应商不存在");
        }
        String model = StrUtil.isNotBlank(modelOverride) ? modelOverride.trim() : provider.getDefaultModel();
        if (StrUtil.isBlank(model)) {
            List<String> models = parseModels(provider.getModelsJson());
            if (!models.isEmpty()) {
                model = models.get(0);
            }
        }
        if (StrUtil.isBlank(model)) {
            throw new ApiException(400, "请先为该供应商添加至少一个模型后再测试连通性");
        }

        String apiKey = StrUtil.isNotBlank(provider.getApiKeyEncrypted())
                ? crypto.decrypt(provider.getApiKeyEncrypted())
                : "";
        String url = resolveCompletionsUrl(provider.getBaseUrl(), provider.getCompletionsPath());

        JSONObject body = new JSONObject()
                .set("model", model)
                .set("stream", false)
                .set("max_tokens", 1)
                .set("messages", new JSONArray()
                        .set(new JSONObject().set("role", "user").set("content", "Hi")));

        long start = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("providerId", provider.getId());
        result.put("providerName", provider.getName());
        result.put("providerType", provider.getProviderType());
        result.put("model", model);

        try {
            HttpRequest req = HttpRequest.post(url)
                    .setProxy(llmProperties.proxyFor(url))
                    .header("Content-Type", "application/json")
                    .body(body.toString())
                    .timeout(20000);
            if (StrUtil.isNotBlank(apiKey)) {
                req.header("Authorization", "Bearer " + apiKey);
            }
            try (HttpResponse resp = req.execute()) {
                long latency = Math.max(1L, System.currentTimeMillis() - start);
                result.put("latencyMs", latency);
                if (!resp.isOk()) {
                    result.put("ok", false);
                    result.put("status", resp.getStatus());
                    result.put("message", formatHttpError(resp.getStatus()));
                    return result;
                }
                String respBody = resp.body();
                String resolvedModel = model;
                if (StrUtil.isNotBlank(respBody) && JSONUtil.isTypeJSONObject(respBody)) {
                    JSONObject json = JSONUtil.parseObj(respBody);
                    if (json.get("error") != null) {
                        result.put("ok", false);
                        result.put("message", "接口返回错误，请检查模型名称与权限");
                        return result;
                    }
                    String returnedModel = json.getStr("model");
                    if (StrUtil.isNotBlank(returnedModel)) {
                        resolvedModel = returnedModel;
                    }
                }
                result.put("ok", true);
                result.put("model", resolvedModel);
                result.put("message", "连接成功");
                return result;
            }
        } catch (Exception e) {
            long latency = Math.max(1L, System.currentTimeMillis() - start);
            result.put("latencyMs", latency);
            result.put("ok", false);
            result.put("message", "连接失败，请检查 Base URL、网络环境或本地服务是否已启动");
            return result;
        }
    }

    /**
     * 供聊天页与 Agent 配置动态读取的安全模型目录（不含 API Key 与内部密钥掩码）。
     */
    public Map<String, Object> availableModels() {
        List<LlmProvider> enabledList = mapper.selectList(
                new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getEnabled, 1)
                        .orderByDesc(LlmProvider::getIsDefault)
                        .orderByAsc(LlmProvider::getId)
        );

        List<Map<String, Object>> providers = new ArrayList<>();
        Long defaultProviderId = null;
        String defaultProviderName = null;
        String defaultProviderType = null;
        String defaultModel = null;

        for (LlmProvider p : enabledList) {
            List<String> models = parseModels(p.getModelsJson());
            String defModel = resolveDefaultModel(p.getDefaultModel(), models);
            if (StrUtil.isNotBlank(defModel) && !models.contains(defModel)) {
                models = new ArrayList<>(models);
                models.add(0, defModel);
            }
            if (models.isEmpty()) {
                continue;
            }
            boolean isDef = Integer.valueOf(1).equals(p.getIsDefault());
            if (defaultProviderId == null || isDef) {
                if (defaultProviderId == null || isDef) {
                    defaultProviderId = p.getId();
                    defaultProviderName = p.getName();
                    defaultProviderType = p.getProviderType();
                    defaultModel = defModel;
                }
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getName());
            item.put("providerType", p.getProviderType());
            item.put("domain", extractHost(p.getBaseUrl()));
            item.put("defaultModel", defModel);
            item.put("isDefault", isDef);
            item.put("models", models);
            providers.add(item);
        }

        boolean hasDbProviders = !providers.isEmpty();
        boolean hasEnvFallback = !demo && isEnvChatConfigured();
        boolean configured = hasDbProviders || hasEnvFallback;

        if (!hasDbProviders && hasEnvFallback) {
            defaultProviderName = "环境变量模型";
            defaultProviderType = "custom";
            defaultModel = llmProperties.getChatModel();
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("configured", configured);
        out.put("hasDbProviders", hasDbProviders);
        out.put("demo", demo);
        out.put("defaultProviderId", defaultProviderId);
        out.put("defaultProviderName", defaultProviderName);
        out.put("defaultProviderType", defaultProviderType);
        out.put("defaultModel", defaultModel);
        out.put("providers", providers);
        return out;
    }

    /**
     * 是否已通过数据库配置了至少一个可用的启用供应商。
     */
    public boolean hasActiveProvider() {
        return resolveTarget(null, null).isPresent();
    }

    /**
     * 解析本次对话实际调用的目标端点（指定供应商 > 默认供应商 > 首个启用供应商）。
     */
    public Optional<ResolvedTarget> resolveTarget(Long providerId, String modelOverride) {
        LlmProvider provider;
        if (providerId != null) {
            provider = mapper.selectById(providerId);
            if (provider == null || !Integer.valueOf(1).equals(provider.getEnabled())) {
                throw new ApiException(400, "所选模型供应商不存在或已停用，请重新选择");
            }
        } else {
            List<LlmProvider> enabledList = mapper.selectList(
                    new LambdaQueryWrapper<LlmProvider>()
                            .eq(LlmProvider::getEnabled, 1)
                            .orderByDesc(LlmProvider::getIsDefault)
                            .orderByAsc(LlmProvider::getId)
            );
            provider = enabledList.stream()
                    .filter(p -> StrUtil.isNotBlank(resolveDefaultModel(p.getDefaultModel(), parseModels(p.getModelsJson()))))
                    .findFirst()
                    .orElse(null);
            if (provider == null) {
                return Optional.empty();
            }
        }

        List<String> models = parseModels(provider.getModelsJson());
        String model = StrUtil.isNotBlank(modelOverride)
                ? modelOverride.trim()
                : resolveDefaultModel(provider.getDefaultModel(), models);
        if (StrUtil.isBlank(model)) {
            throw new ApiException(400, "供应商「" + provider.getName() + "」尚未配置可用模型");
        }

        String apiKey = StrUtil.isNotBlank(provider.getApiKeyEncrypted())
                ? crypto.decrypt(provider.getApiKeyEncrypted())
                : "";
        String url = resolveCompletionsUrl(provider.getBaseUrl(), provider.getCompletionsPath());
        return Optional.of(new ResolvedTarget(
                provider.getId(),
                provider.getName(),
                provider.getProviderType(),
                url,
                apiKey,
                model
        ));
    }

    public boolean isEnvChatConfigured() {
        return StrUtil.isNotBlank(llmProperties.getChatBaseUrl())
                && StrUtil.isNotBlank(llmProperties.getChatModel())
                && (StrUtil.isNotBlank(llmProperties.getChatApiKey()) || isLocalUrl(llmProperties.getChatBaseUrl()));
    }

    /**
     * 智能拼接 Base URL 与 Completions 路径，避免出现 /v1/v1/chat/completions。
     */
    public static String resolveCompletionsUrl(String baseUrl, String completionsPath) {
        String base = trimTrailingSlashes(baseUrl);
        String path = normalizeCompletionsPath(completionsPath);
        if (base.toLowerCase(Locale.ROOT).endsWith("/v1") && path.toLowerCase(Locale.ROOT).startsWith("/v1/")) {
            path = path.substring(3);
        }
        return base + path;
    }

    static List<String> buildModelsEndpoints(String normalizedBase) {
        String lower = normalizedBase.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (lower.endsWith("/v1")) {
            urls.add(normalizedBase + "/models");
        } else if (lower.matches(".*/(v\\d+|openai)$")) {
            urls.add(normalizedBase + "/models");
            urls.add(normalizedBase + "/v1/models");
        } else {
            urls.add(normalizedBase + "/v1/models");
            urls.add(normalizedBase + "/models");
        }
        return List.copyOf(urls);
    }

    static List<String> extractModelIds(String body) {
        if (StrUtil.isBlank(body)) {
            return List.of();
        }
        Set<String> ids = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        try {
            if (JSONUtil.isTypeJSONObject(body)) {
                JSONObject obj = JSONUtil.parseObj(body);
                collectIdsFromArray(obj.getJSONArray("data"), ids);
                collectIdsFromArray(obj.getJSONArray("models"), ids);
            } else if (JSONUtil.isTypeJSONArray(body)) {
                collectIdsFromArray(JSONUtil.parseArray(body), ids);
            }
        } catch (Exception ignored) {
            return List.of();
        }
        return List.copyOf(ids);
    }

    private static void collectIdsFromArray(JSONArray arr, Set<String> out) {
        if (arr == null) return;
        for (Object item : arr) {
            if (item instanceof String s && StrUtil.isNotBlank(s)) {
                out.add(s.trim());
            } else if (item instanceof JSONObject obj) {
                String id = obj.getStr("id");
                if (StrUtil.isBlank(id)) id = obj.getStr("name");
                if (StrUtil.isBlank(id)) id = obj.getStr("model");
                if (StrUtil.isNotBlank(id)) {
                    out.add(id.trim());
                }
            }
        }
    }

    private void clearDefaultFlag() {
        mapper.update(null, new LambdaUpdateWrapper<LlmProvider>()
                .eq(LlmProvider::getIsDefault, 1)
                .set(LlmProvider::getIsDefault, 0));
    }

    private void ensureAnyEnabledDefault() {
        boolean hasDefault = mapper.selectCount(
                new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getEnabled, 1)
                        .eq(LlmProvider::getIsDefault, 1)
        ) > 0;
        if (hasDefault) return;
        LlmProvider candidate = mapper.selectOne(
                new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getEnabled, 1)
                        .orderByAsc(LlmProvider::getId)
                        .last("LIMIT 1")
        );
        if (candidate != null) {
            candidate.setIsDefault(1);
            candidate.setUpdateTime(LocalDateTime.now());
            mapper.updateById(candidate);
        }
    }

    private ProviderView toView(LlmProvider p) {
        List<String> models = parseModels(p.getModelsJson());
        return new ProviderView(
                p.getId(),
                p.getName(),
                p.getProviderType(),
                p.getBaseUrl(),
                normalizeCompletionsPath(p.getCompletionsPath()),
                p.getApiKeyMask() == null ? "" : p.getApiKeyMask(),
                StrUtil.isNotBlank(p.getApiKeyEncrypted()),
                models,
                p.getDefaultModel() == null ? "" : p.getDefaultModel(),
                Integer.valueOf(1).equals(p.getIsDefault()),
                Integer.valueOf(1).equals(p.getEnabled()),
                p.getCreateTime(),
                p.getUpdateTime()
        );
    }

    private static String requireName(String name) {
        if (StrUtil.isBlank(name)) {
            throw new ApiException(400, "请输入供应商名称");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 100) {
            throw new ApiException(400, "供应商名称不能超过 100 个字符");
        }
        return trimmed;
    }

    private static String normalizeProviderType(String type) {
        if (StrUtil.isBlank(type)) {
            return "custom";
        }
        String clean = type.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (clean.isEmpty()) {
            return "custom";
        }
        return clean.length() > 50 ? clean.substring(0, 50) : clean;
    }

    public static String normalizeAndValidateBaseUrl(String baseUrl) {
        if (StrUtil.isBlank(baseUrl)) {
            throw new ApiException(400, "请输入有效的 API Base URL");
        }
        String trimmed = trimTrailingSlashes(baseUrl.trim());
        try {
            URI uri = URI.create(trimmed);
            if (!Set.of("http", "https").contains(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getQuery() != null
                    || uri.getFragment() != null) {
                throw new IllegalArgumentException();
            }
        } catch (Exception e) {
            throw new ApiException(400, "API Base URL 必须为合法的 http:// 或 https:// 基础地址");
        }
        return trimmed;
    }

    private static String normalizeCompletionsPath(String path) {
        if (StrUtil.isBlank(path)) {
            return DEFAULT_COMPLETIONS_PATH;
        }
        String trimmed = path.trim();
        if (!trimmed.startsWith("/")) {
            trimmed = "/" + trimmed;
        }
        if (trimmed.length() > 200) {
            throw new ApiException(400, "Completions 路径过长");
        }
        return trimmed;
    }

    private static List<String> normalizeModels(List<String> rawModels, String defaultModel) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (rawModels != null) {
            for (String m : rawModels) {
                if (StrUtil.isNotBlank(m)) {
                    set.add(m.trim());
                }
            }
        }
        if (StrUtil.isNotBlank(defaultModel)) {
            set.add(defaultModel.trim());
        }
        return List.copyOf(set);
    }

    private static String resolveDefaultModel(String requestedDefault, List<String> models) {
        if (StrUtil.isNotBlank(requestedDefault)) {
            return requestedDefault.trim();
        }
        return models.isEmpty() ? "" : models.get(0);
    }

    private static List<String> parseModels(String json) {
        if (StrUtil.isBlank(json)) {
            return List.of();
        }
        try {
            JSONArray arr = JSONUtil.parseArray(json);
            List<String> list = new ArrayList<>();
            for (Object o : arr) {
                if (o != null && StrUtil.isNotBlank(o.toString())) {
                    list.add(o.toString().trim());
                }
            }
            return list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String trimTrailingSlashes(String url) {
        if (url == null) return "";
        return url.trim().replaceAll("/+$", "");
    }

    private static String extractHost(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl);
            if (uri.getPort() > 0) {
                return uri.getHost() + ":" + uri.getPort();
            }
            return uri.getHost() == null ? "" : uri.getHost();
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isLocalUrl(String url) {
        try {
            String host = URI.create(url.trim()).getHost();
            return host != null && (host.equalsIgnoreCase("localhost")
                    || host.equals("127.0.0.1")
                    || host.equals("::1")
                    || host.equals("[::1]"));
        } catch (Exception e) {
            return false;
        }
    }

    private static String formatHttpError(int status) {
        if (status == 401 || status == 403) {
            return "鉴权失败（HTTP " + status + "），请检查 API Key 是否有效或余额是否充足";
        }
        if (status == 404) {
            return "接口地址不存在（HTTP 404），请检查 Base URL、Completions 路径或模型名称";
        }
        if (status == 429) {
            return "请求频率受限或额度不足（HTTP 429）";
        }
        return "模型接口返回异常（HTTP " + status + "），请检查模型名称与服务状态";
    }
}
