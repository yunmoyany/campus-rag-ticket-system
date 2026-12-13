package com.campus.qa.controller;

import com.campus.qa.auth.AdminOnly;
import com.campus.qa.common.Result;
import com.campus.qa.service.LlmProviderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 多模型供应商与自定义 OpenAI 兼容 API 管理接口。
 */
@RestController
@RequestMapping("/api/providers")
@RequiredArgsConstructor
public class ProviderController {

    private final LlmProviderService service;

    public record FetchModelsRequest(String baseUrl, String apiKey, Long providerId) {}
    public record TestProviderRequest(String model) {}

    /** 返回 15 家预置厂商元数据。 */
    @AdminOnly
    @GetMapping("/presets")
    public Result<?> presets() {
        return Result.ok(service.listPresets());
    }

    /** 供应商列表（仅返回脱敏掩码，绝不下发明文 API Key）。 */
    @AdminOnly
    @GetMapping
    public Result<?> list() {
        return Result.ok(service.listAll());
    }

    /** 新建供应商（API Key 经 AES-256-GCM 加密后落库）。 */
    @AdminOnly
    @PostMapping
    public Result<?> create(@RequestBody LlmProviderService.SaveRequest request) {
        return Result.ok(service.create(request));
    }

    /** 编辑供应商（API Key 留空时保持原密钥不变）。 */
    @AdminOnly
    @PutMapping("/{id}")
    public Result<?> update(@PathVariable Long id, @RequestBody LlmProviderService.SaveRequest request) {
        return Result.ok(service.update(id, request));
    }

    /** 删除供应商。 */
    @AdminOnly
    @DeleteMapping("/{id}")
    public Result<?> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(Map.of("deleted", true));
    }

    /** 设为系统默认供应商。 */
    @AdminOnly
    @PostMapping("/{id}/default")
    public Result<?> setDefault(@PathVariable Long id) {
        return Result.ok(service.setDefault(id));
    }

    /** 服务端代理自动探测 /v1/models 或 /models 并返回排序模型列表。 */
    @AdminOnly
    @PostMapping("/fetch-models")
    public Result<?> fetchModels(@RequestBody FetchModelsRequest request) {
        return Result.ok(service.fetchModels(request.baseUrl(), request.apiKey(), request.providerId()));
    }

    /** 使用最小 max_tokens 发送真实探活请求，返回模型名与耗时（ms）。 */
    @AdminOnly
    @PostMapping("/{id}/test")
    public Result<?> test(@PathVariable Long id, @RequestBody(required = false) TestProviderRequest request) {
        String model = request == null ? null : request.model();
        return Result.ok(service.testProvider(id, model));
    }

    /** 供聊天页与 Agent 配置页动态读取已启用供应商与可用模型列表（登录用户可见，不含任何密钥或掩码）。 */
    @GetMapping("/available")
    public Result<?> available() {
        return Result.ok(service.availableModels());
    }
}
