package com.campus.qa.service;

import java.util.List;

/**
 * 15 家预置大模型供应商元数据目录（含国内、国际、聚合与本地、自定义兜底）。
 */
public final class ProviderPresetCatalog {

    private ProviderPresetCatalog() {}

    public record ProviderPreset(
            String name,
            String providerType,
            String category,
            String categoryLabel,
            String domain,
            String description,
            String baseUrl,
            String completionsPath,
            String defaultModel,
            List<String> models,
            boolean requiresApiKey,
            int quickOrder
    ) {}

    private static final List<ProviderPreset> PRESETS = List.of(
            // 国内厂商 (8)
            new ProviderPreset(
                    "DeepSeek",
                    "deepseek",
                    "china",
                    "国内厂商",
                    "deepseek.com",
                    "高性价比对话与深度推理模型",
                    "https://api.deepseek.com",
                    "/v1/chat/completions",
                    "deepseek-chat",
                    List.of("deepseek-chat", "deepseek-reasoner"),
                    true,
                    1
            ),
            new ProviderPreset(
                    "通义千问 / 阿里云百炼",
                    "qwen",
                    "china",
                    "国内厂商",
                    "dashscope.aliyuncs.com",
                    "阿里云百炼 DashScope OpenAI 兼容模式",
                    "https://dashscope.aliyuncs.com/compatible-mode",
                    "/v1/chat/completions",
                    "qwen-plus",
                    List.of("qwen-plus", "qwen-max", "qwen-turbo", "qwen-long"),
                    true,
                    2
            ),
            new ProviderPreset(
                    "Kimi（月之暗面）",
                    "kimi",
                    "china",
                    "国内厂商",
                    "moonshot.cn",
                    "Moonshot AI 长上下文与 Kimi K2 模型",
                    "https://api.moonshot.cn",
                    "/v1/chat/completions",
                    "moonshot-v1-8k",
                    List.of("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k", "kimi-k2-0711-preview"),
                    true,
                    3
            ),
            new ProviderPreset(
                    "火山引擎 / 豆包",
                    "doubao",
                    "china",
                    "国内厂商",
                    "volcengine.com",
                    "字节跳动火山方舟大模型推理平台",
                    "https://ark.cn-beijing.volces.com/api/v3",
                    "/chat/completions",
                    "doubao-1-5-pro-32k-250115",
                    List.of("doubao-1-5-pro-32k-250115", "doubao-1-5-lite-32k-250115"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "智谱 GLM",
                    "zhipu",
                    "china",
                    "国内厂商",
                    "open.bigmodel.cn",
                    "智谱 AI 开放平台 GLM 系列大模型",
                    "https://open.bigmodel.cn/api/paas/v4",
                    "/chat/completions",
                    "glm-4-plus",
                    List.of("glm-4-plus", "glm-4-air", "glm-4-flash"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "MiniMax",
                    "minimax",
                    "china",
                    "国内厂商",
                    "minimaxi.com",
                    "MiniMax 开放平台对话与长文本模型",
                    "https://api.minimax.chat",
                    "/v1/chat/completions",
                    "MiniMax-Text-01",
                    List.of("MiniMax-Text-01", "abab6.5s-chat"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "腾讯混元",
                    "hunyuan",
                    "china",
                    "国内厂商",
                    "cloud.tencent.com",
                    "腾讯云混元大模型 OpenAI 兼容接入",
                    "https://api.hunyuan.cloud.tencent.com",
                    "/v1/chat/completions",
                    "hunyuan-turbo",
                    List.of("hunyuan-turbo", "hunyuan-pro", "hunyuan-lite"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "百度千帆",
                    "qianfan",
                    "china",
                    "国内厂商",
                    "qianfan.baidubce.com",
                    "百度智能云千帆大模型平台 V2 接口",
                    "https://qianfan.baidubce.com/v2",
                    "/chat/completions",
                    "ernie-4.5-8k-preview",
                    List.of("ernie-4.5-8k-preview", "ernie-4.0-turbo-8k", "ernie-speed-128k"),
                    true,
                    0
            ),
            // 国际厂商 (3)
            new ProviderPreset(
                    "OpenAI",
                    "openai",
                    "global",
                    "国际厂商",
                    "openai.com",
                    "GPT 系列与推理模型官方协议端点",
                    "https://api.openai.com",
                    "/v1/chat/completions",
                    "gpt-4o-mini",
                    List.of("gpt-4o", "gpt-4o-mini", "o3-mini"),
                    true,
                    4
            ),
            new ProviderPreset(
                    "Google Gemini",
                    "gemini",
                    "global",
                    "国际厂商",
                    "ai.google.dev",
                    "Google Gemini OpenAI 兼容协议端点",
                    "https://generativelanguage.googleapis.com/v1beta/openai",
                    "/chat/completions",
                    "gemini-2.5-flash",
                    List.of("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.0-flash"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "Anthropic Claude",
                    "claude",
                    "global",
                    "国际厂商",
                    "anthropic.com",
                    "Claude OpenAI 兼容接入或代理网关",
                    "https://api.anthropic.com",
                    "/v1/chat/completions",
                    "claude-3-7-sonnet-20250219",
                    List.of("claude-3-7-sonnet-20250219", "claude-3-5-sonnet-20241022", "claude-3-5-haiku-20241022"),
                    true,
                    0
            ),
            // 聚合与本地 (3)
            new ProviderPreset(
                    "OpenRouter",
                    "openrouter",
                    "aggregator_local",
                    "聚合与本地",
                    "openrouter.ai",
                    "全球多模型统一路由聚合平台",
                    "https://openrouter.ai/api",
                    "/v1/chat/completions",
                    "openai/gpt-4o-mini",
                    List.of("openai/gpt-4o-mini", "anthropic/claude-3.5-sonnet", "deepseek/deepseek-chat"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "硅基流动 SiliconFlow",
                    "siliconflow",
                    "aggregator_local",
                    "聚合与本地",
                    "siliconflow.cn",
                    "国内高速开源模型推理聚合云",
                    "https://api.siliconflow.cn",
                    "/v1/chat/completions",
                    "Qwen/Qwen2.5-72B-Instruct",
                    List.of("Qwen/Qwen2.5-72B-Instruct", "deepseek-ai/DeepSeek-V3", "deepseek-ai/DeepSeek-R1"),
                    true,
                    0
            ),
            new ProviderPreset(
                    "本地 Ollama",
                    "ollama",
                    "aggregator_local",
                    "聚合与本地",
                    "localhost:11434",
                    "本机离线私有化部署，API Key 可留空",
                    "http://127.0.0.1:11434",
                    "/v1/chat/completions",
                    "qwen2.5:7b",
                    List.of("qwen2.5:7b", "deepseek-r1:7b", "llama3.1:8b"),
                    false,
                    5
            ),
            // 兜底 (1)
            new ProviderPreset(
                    "自定义 OpenAI 兼容",
                    "custom",
                    "custom",
                    "自定义",
                    "OneAPI / NewAPI / 任意兼容接口",
                    "自由接入 OneAPI、NewAPI 中转站或任意自建兼容端点",
                    "",
                    "/v1/chat/completions",
                    "",
                    List.of(),
                    false,
                    0
            )
    );

    public static List<ProviderPreset> presets() {
        return PRESETS;
    }
}
