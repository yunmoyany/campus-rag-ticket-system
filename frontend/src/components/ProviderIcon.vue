<template>
  <span
    class="pv-icon"
    :class="`pv-icon--${brand}`"
    :style="boxStyle"
    :title="title || brandLabel"
    aria-hidden="true"
  >
    <span v-if="officialSvg" class="pv-svg-slot" v-html="officialSvg"></span>
    <!-- 兜底：通用 OpenAI 兼容 API 插头图标 -->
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
import { computed, getCurrentInstance } from 'vue'
import deepseekSvg from '../assets/providers/deepseek.svg?raw'
import qwenSvg from '../assets/providers/qwen.svg?raw'
import kimiSvg from '../assets/providers/kimi.svg?raw'
import doubaoSvg from '../assets/providers/doubao.svg?raw'
import zhipuSvg from '../assets/providers/zhipu.svg?raw'
import minimaxSvg from '../assets/providers/minimax.svg?raw'
import hunyuanSvg from '../assets/providers/hunyuan.svg?raw'
import qianfanSvg from '../assets/providers/qianfan.svg?raw'
import openaiSvg from '../assets/providers/openai.svg?raw'
import geminiSvg from '../assets/providers/gemini.svg?raw'
import claudeSvg from '../assets/providers/claude.svg?raw'
import openrouterSvg from '../assets/providers/openrouter.svg?raw'
import siliconflowSvg from '../assets/providers/siliconflow.svg?raw'
import ollamaSvg from '../assets/providers/ollama.svg?raw'

const OFFICIAL_SVGS = {
  deepseek: deepseekSvg,
  qwen: qwenSvg,
  kimi: kimiSvg,
  doubao: doubaoSvg,
  zhipu: zhipuSvg,
  minimax: minimaxSvg,
  hunyuan: hunyuanSvg,
  qianfan: qianfanSvg,
  openai: openaiSvg,
  gemini: geminiSvg,
  claude: claudeSvg,
  openrouter: openrouterSvg,
  siliconflow: siliconflowSvg,
  ollama: ollamaSvg
}

const uidPrefix = `pvi${getCurrentInstance()?.uid ?? Math.random().toString(36).slice(2, 7)}_`

const props = defineProps({
  providerType: { type: String, default: '' },
  baseUrl: { type: String, default: '' },
  domain: { type: String, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 32 },
  title: { type: String, default: '' }
})

const KNOWN_BRANDS = new Set(Object.keys(OFFICIAL_SVGS))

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

/** 隔离官方 SVG 内部的渐变 ID，避免同页渲染多个相同厂商图标时 linearGradient 冲突 */
const officialSvg = computed(() => {
  const raw = OFFICIAL_SVGS[brand.value]
  if (!raw) return ''
  return raw
    .replace(/\bid="([^"]+)"/g, (_, id) => `id="${uidPrefix}${id}"`)
    .replace(/url\(#([^)]+)\)/g, (_, id) => `url(#${uidPrefix}${id})`)
})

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
  border: 1px solid #EAE5DC;
  background: #FFFFFF;
  color: #18181B;
}
.pv-svg-slot {
  width: 68%;
  height: 68%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.pv-icon :deep(svg),
.pv-icon > svg {
  width: 100%;
  height: 100%;
  display: block;
}
.pv-icon--custom {
  background: #F7EEE4;
  border-color: #EAD8C3;
}
.pv-icon--custom > svg {
  width: 68%;
  height: 68%;
}
</style>
