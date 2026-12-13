<template>
  <span
    class="pv-icon"
    :class="`pv-icon--${brand}`"
    :style="boxStyle"
    :title="title || brandLabel"
    aria-hidden="true"
  >
    <!-- 1. DeepSeek -->
    <svg v-if="brand === 'deepseek'" viewBox="0 0 24 24" fill="none">
      <path
        d="M19.8 9.2c-.8-1.4-2.2-2.2-3.9-2.2-1.1 0-2.1.4-2.9 1.1-.7-.5-1.6-.8-2.6-.8-2.6 0-4.7 1.8-5.1 4.2-.8.3-1.5.9-1.9 1.7-.4.8-.3 1.7.1 2.4.7 1.2 2.2 1.9 4.3 1.9h6.8c3.3 0 5.9-2.3 5.9-5.3 0-1.1-.3-2.1-.7-3Z"
        fill="#4D6BFE"
        fill-opacity="0.16"
        stroke="#4D6BFE"
        stroke-width="1.65"
        stroke-linejoin="round"
      />
      <path
        d="M5.2 11.7c-.8-.6-1.6-.8-2.4-.7.4 1.1.8 1.9 1.4 2.4"
        stroke="#4D6BFE"
        stroke-width="1.55"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <circle cx="15.2" cy="11.3" r="1.15" fill="#4D6BFE" />
      <path d="M12.2 14.3c1.2.7 2.8.7 4 0" stroke="#4D6BFE" stroke-width="1.4" stroke-linecap="round" />
    </svg>

    <!-- 2. 通义千问 / 阿里云百炼 -->
    <svg v-else-if="brand === 'qwen'" viewBox="0 0 24 24" fill="none">
      <path
        d="M12 3.2 14.6 9.4 20.8 12l-6.2 2.6L12 20.8l-2.6-6.2L3.2 12l6.2-2.6L12 3.2Z"
        fill="#615CED"
        fill-opacity="0.15"
        stroke="#615CED"
        stroke-width="1.65"
        stroke-linejoin="round"
      />
      <circle cx="12" cy="12" r="2.1" fill="#615CED" />
    </svg>

    <!-- 3. Kimi（月之暗面） -->
    <svg v-else-if="brand === 'kimi'" viewBox="0 0 24 24" fill="none">
      <path
        d="M16.9 15.6A6.8 6.8 0 0 1 8.4 7.1a6.9 6.9 0 1 0 8.5 8.5Z"
        fill="#1E242B"
        fill-opacity="0.14"
        stroke="#1E242B"
        stroke-width="1.7"
        stroke-linejoin="round"
      />
      <path d="M16.5 5.2v3.4M14.8 6.9h3.4" stroke="#1E242B" stroke-width="1.55" stroke-linecap="round" />
    </svg>

    <!-- 4. 火山引擎 / 豆包 -->
    <svg v-else-if="brand === 'doubao'" viewBox="0 0 24 24" fill="none">
      <path
        d="M12 3.8 19.6 18.2a1 1 0 0 1-.88 1.46H5.28a1 1 0 0 1-.88-1.46L12 3.8Z"
        fill="#EE5A36"
        fill-opacity="0.14"
        stroke="#EE5A36"
        stroke-width="1.65"
        stroke-linejoin="round"
      />
      <path
        d="M12 10.2 15.6 17H8.4L12 10.2Z"
        fill="#3370FF"
        fill-opacity="0.22"
        stroke="#3370FF"
        stroke-width="1.45"
        stroke-linejoin="round"
      />
    </svg>

    <!-- 5. 智谱 GLM -->
    <svg v-else-if="brand === 'zhipu'" viewBox="0 0 24 24" fill="none">
      <rect x="4" y="4" width="16" height="16" rx="4" fill="#3859FF" fill-opacity="0.13" stroke="#3859FF" stroke-width="1.6" />
      <path d="M8.2 8.8h7.6l-7.6 6.4h7.6" stroke="#3859FF" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
    </svg>

    <!-- 6. MiniMax -->
    <svg v-else-if="brand === 'minimax'" viewBox="0 0 24 24" fill="none">
      <path d="M4.5 14.5v-5M8.2 17.5v-11M12 15.2V8.8M15.8 17.5v-11M19.5 14.5v-5" stroke="#E5486D" stroke-width="2" stroke-linecap="round" />
    </svg>

    <!-- 7. 腾讯混元 -->
    <svg v-else-if="brand === 'hunyuan'" viewBox="0 0 24 24" fill="none">
      <circle cx="12" cy="12" r="7.6" stroke="#0052D9" stroke-width="1.6" stroke-opacity="0.3" />
      <path
        d="M7.2 14.8c1.1 2 4.3 2.8 7 1.4 2.7-1.4 4-4.5 2.7-6.9-1.1-2-4.3-2.8-7-1.4-2.7 1.4-4 4.5-2.7 6.9Z"
        fill="#0052D9"
        fill-opacity="0.14"
        stroke="#0052D9"
        stroke-width="1.65"
      />
      <circle cx="12" cy="12" r="1.8" fill="#0052D9" />
    </svg>

    <!-- 8. 百度千帆 -->
    <svg v-else-if="brand === 'qianfan'" viewBox="0 0 24 24" fill="none">
      <path
        d="M12.2 4.2v13.2H5.8c.9-5.2 3.1-9.8 6.4-13.2Z"
        fill="#2932E1"
        fill-opacity="0.18"
        stroke="#2932E1"
        stroke-width="1.6"
        stroke-linejoin="round"
      />
      <path
        d="M14.4 7.6c2.2 2.4 3.5 5.8 3.9 9.8h-3.9V7.6Z"
        fill="#2932E1"
        fill-opacity="0.32"
        stroke="#2932E1"
        stroke-width="1.5"
        stroke-linejoin="round"
      />
      <path d="M4.5 19.6h15" stroke="#2932E1" stroke-width="1.65" stroke-linecap="round" />
    </svg>

    <!-- 9. OpenAI -->
    <svg v-else-if="brand === 'openai'" viewBox="0 0 24 24" fill="none">
      <circle cx="12" cy="12" r="2.6" stroke="#10A37F" stroke-width="1.5" />
      <path
        d="M12 4.2a3.3 3.3 0 0 1 3.1 2.2l1.6 2.8a3.3 3.3 0 0 1-.4 3.8l-1.6 2.8a3.3 3.3 0 0 1-3.5 1.6H8.9a3.3 3.3 0 0 1-3.1-2.2l-1.6-2.8a3.3 3.3 0 0 1 .4-3.8l1.6-2.8A3.3 3.3 0 0 1 9.7 4.2H12Z"
        fill="#10A37F"
        fill-opacity="0.12"
        stroke="#10A37F"
        stroke-width="1.55"
        stroke-linejoin="round"
      />
      <path d="M12 4.4v5M18.3 8.4l-4.2 2.4M18.3 15.6l-4.2-2.4M12 19.6v-5M5.7 15.6l4.2-2.4M5.7 8.4l4.2 2.4" stroke="#10A37F" stroke-width="1.4" stroke-linecap="round" />
    </svg>

    <!-- 10. Google Gemini -->
    <svg v-else-if="brand === 'gemini'" viewBox="0 0 24 24" fill="none">
      <path
        d="M12 3.2c.6 4.7 4.1 8.2 8.8 8.8-4.7.6-8.2 4.1-8.8 8.8-.6-4.7-4.1-8.2-8.8-8.8 4.7-.6 8.2-4.1 8.8-8.8Z"
        fill="#4285F4"
        fill-opacity="0.2"
        stroke="#4285F4"
        stroke-width="1.65"
        stroke-linejoin="round"
      />
      <circle cx="12" cy="12" r="1.4" fill="#6E5EF7" />
    </svg>

    <!-- 11. Anthropic Claude -->
    <svg v-else-if="brand === 'claude'" viewBox="0 0 24 24" fill="none">
      <path
        d="M12 4v16M4 12h16M6.3 6.3l11.4 11.4M17.7 6.3 6.3 17.7"
        stroke="#D97757"
        stroke-width="1.85"
        stroke-linecap="round"
      />
      <circle cx="12" cy="12" r="2.2" fill="#FFF7F3" stroke="#D97757" stroke-width="1.5" />
    </svg>

    <!-- 12. OpenRouter -->
    <svg v-else-if="brand === 'openrouter'" viewBox="0 0 24 24" fill="none">
      <circle cx="6" cy="12" r="2.2" fill="#6366F1" />
      <circle cx="17.8" cy="6.6" r="2" fill="#6366F1" fill-opacity="0.25" stroke="#6366F1" stroke-width="1.6" />
      <circle cx="17.8" cy="12" r="2" fill="#6366F1" fill-opacity="0.25" stroke="#6366F1" stroke-width="1.6" />
      <circle cx="17.8" cy="17.4" r="2" fill="#6366F1" fill-opacity="0.25" stroke="#6366F1" stroke-width="1.6" />
      <path d="M8.2 12h7.6M8 11l7.8-4M8 13l7.8 4" stroke="#6366F1" stroke-width="1.55" stroke-linecap="round" />
    </svg>

    <!-- 13. 硅基流动 SiliconFlow -->
    <svg v-else-if="brand === 'siliconflow'" viewBox="0 0 24 24" fill="none">
      <path
        d="M7.5 6.8h8.8a2.2 2.2 0 0 1 0 4.4H8.7a2.2 2.2 0 0 0 0 4.4h7.8"
        stroke="#7C3AED"
        stroke-width="1.9"
        stroke-linecap="round"
      />
      <circle cx="6.2" cy="6.8" r="1.8" fill="#7C3AED" />
      <circle cx="17.8" cy="15.6" r="1.8" fill="#7C3AED" />
      <path d="M6.2 18.8h6.4" stroke="#7C3AED" stroke-width="1.5" stroke-opacity="0.45" stroke-linecap="round" />
    </svg>

    <!-- 14. 本地 Ollama -->
    <svg v-else-if="brand === 'ollama'" viewBox="0 0 24 24" fill="none">
      <path
        d="M8.2 10.2V6.4c0-.9.6-1.6 1.4-1.6.7 0 1.2.6 1.3 1.4l.3 2.2h1.6l.3-2.2c.1-.8.6-1.4 1.3-1.4.8 0 1.4.7 1.4 1.6v3.8c1.1.9 1.7 2.2 1.7 3.7 0 2.9-2.4 5.1-5.5 5.1s-5.5-2.2-5.5-5.1c0-1.5.6-2.8 1.7-3.7Z"
        fill="#1E293B"
        fill-opacity="0.12"
        stroke="#1E293B"
        stroke-width="1.65"
        stroke-linejoin="round"
      />
      <circle cx="10.1" cy="13.2" r="1" fill="#1E293B" />
      <circle cx="13.9" cy="13.2" r="1" fill="#1E293B" />
      <path d="M11 15.6c.6.5 1.4.5 2 0" stroke="#1E293B" stroke-width="1.4" stroke-linecap="round" />
    </svg>

    <!-- 15. 兜底：通用 OpenAI 兼容 API 插头图标 -->
    <svg v-else viewBox="0 0 24 24" fill="none">
      <path
        d="M9.5 4.8v4.2M14.5 4.8v4.2M7 9h10v2.8a5 5 0 0 1-10 0V9ZM12 16.8V20"
        stroke="#8A4A20"
        stroke-width="1.75"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path d="M7 9h10v2.8a5 5 0 0 1-10 0V9Z" fill="#B4652F" fill-opacity="0.15" />
    </svg>
  </span>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  providerType: { type: String, default: '' },
  baseUrl: { type: String, default: '' },
  domain: { type: String, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 32 },
  title: { type: String, default: '' }
})

const KNOWN_BRANDS = new Set([
  'deepseek', 'qwen', 'kimi', 'doubao', 'zhipu', 'minimax', 'hunyuan', 'qianfan',
  'openai', 'gemini', 'claude', 'openrouter', 'siliconflow', 'ollama'
])

const BRAND_LABELS = {
  deepseek: 'DeepSeek',
  qwen: '通义千问 / 阿里云百炼',
  kimi: 'Kimi（月之暗面）',
  doubao: '火山引擎 / 豆包',
  zhipu: '智谱 GLM',
  minimax: 'MiniMax',
  hunyuan: '腾讯混元',
  qianfan: '百度千帆',
  openai: 'OpenAI',
  gemini: 'Google Gemini',
  claude: 'Anthropic Claude',
  openrouter: 'OpenRouter',
  siliconflow: '硅基流动 SiliconFlow',
  ollama: '本地 Ollama',
  custom: '自定义 OpenAI 兼容'
}

const MATCH_RULES = [
  ['deepseek', /deepseek|深度求索/i],
  ['qwen', /dashscope|aliyuncs|qwen|tongyi|通义|百炼|千问|阿里云/i],
  ['kimi', /moonshot|kimi|月之暗面/i],
  ['doubao', /volces|volcengine|doubao|ark\.cn-|火山|豆包/i],
  ['zhipu', /bigmodel|zhipu|chatglm|\bglm\b|智谱/i],
  ['minimax', /minimax|minimaxi|海螺/i],
  ['hunyuan', /hunyuan|tencent|混元|腾讯/i],
  ['qianfan', /qianfan|baidubce|ernie|千帆|百度|文心/i],
  ['openrouter', /openrouter/i],
  ['siliconflow', /siliconflow|硅基流动|硅基/i],
  ['ollama', /ollama|:11434\b/i],
  ['gemini', /generativelanguage|googleapis|gemini|\bgoogle\b/i],
  ['claude', /anthropic|claude/i],
  ['openai', /openai|chatgpt|\bgpt\b/i]
]

/** 智能回退识别：优先 providerType，自定义或未知时按 baseUrl 域名与名称关键字自动识别品牌 */
const brand = computed(() => {
  const rawType = String(props.providerType || '').trim().toLowerCase()
  if (rawType && rawType !== 'custom' && KNOWN_BRANDS.has(rawType)) {
    return rawType
  }
  const haystack = `${rawType} ${props.baseUrl || ''} ${props.domain || ''} ${props.name || ''}`
  for (const [key, pattern] of MATCH_RULES) {
    if (pattern.test(haystack)) return key
  }
  return 'custom'
})

const brandLabel = computed(() => BRAND_LABELS[brand.value] || '自定义 OpenAI 兼容')

const boxStyle = computed(() => {
  const px = Math.max(16, Number(props.size) || 32)
  const radius = Math.max(5, Math.round(px * 0.26))
  return {
    width: `${px}px`,
    height: `${px}px`,
    borderRadius: `${radius}px`
  }
})
</script>

<style scoped>
.pv-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border: 1px solid rgba(27, 25, 22, 0.08);
  background: #F7F5F0;
}
.pv-icon svg {
  width: 68%;
  height: 68%;
  display: block;
}
.pv-icon--deepseek { background: #EEF2FF; border-color: #DCE4FF; }
.pv-icon--qwen { background: #F1F0FF; border-color: #E0DDFE; }
.pv-icon--kimi { background: #F2F4F7; border-color: #E2E6EC; }
.pv-icon--doubao { background: #FFF2EE; border-color: #FADDD5; }
.pv-icon--zhipu { background: #EEF2FF; border-color: #DBE3FF; }
.pv-icon--minimax { background: #FFF0F3; border-color: #FAD9E1; }
.pv-icon--hunyuan { background: #ECF3FF; border-color: #D7E6FF; }
.pv-icon--qianfan { background: #EEF0FF; border-color: #DCDFFE; }
.pv-icon--openai { background: #EAF7F2; border-color: #D2EDE2; }
.pv-icon--gemini { background: #EEF4FF; border-color: #D9E6FF; }
.pv-icon--claude { background: #FDF2EC; border-color: #F6DDD0; }
.pv-icon--openrouter { background: #F1F1FE; border-color: #DFE0FC; }
.pv-icon--siliconflow { background: #F4EEFF; border-color: #E5D7FE; }
.pv-icon--ollama { background: #F1F5F9; border-color: #DFE7EF; }
.pv-icon--custom { background: #F7EEE4; border-color: #EAD8C3; }
</style>
