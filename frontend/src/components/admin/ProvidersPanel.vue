<template>
  <div class="wx-docs pv-page">
    <!-- 顶部标题栏 -->
    <div class="wx-phead pv-head">
      <div class="pv-head-left">
        <h2>模型供应商</h2>
        <span class="cnt">RAG 回答输出模型 · {{ providers.length }} 家已配置</span>
        <span v-if="activeDefaultSummary" class="pv-default-pill">
          <ProviderIcon
            :provider-type="activeDefaultSummary.providerType"
            :base-url="activeDefaultSummary.baseUrl"
            :name="activeDefaultSummary.name"
            :size="18"
          />
          <span>当前默认：<b>{{ activeDefaultSummary.name }}</b> · {{ activeDefaultSummary.defaultModel || '未选模型' }}</span>
        </span>
        <span v-else class="pv-default-pill empty">暂未配置默认对话模型</span>
      </div>
      <button type="button" class="wx-btn p pv-add-btn" @click="openPicker">
        <span>＋ 添加供应商</span>
      </button>
    </div>

    <!-- 页面顶部快捷条：5 个最常用厂商 + 全部厂商/自定义入口 -->
    <div class="pv-quickbar">
      <span class="pv-quick-lbl">快捷接入</span>
      <div class="pv-quick-list">
        <button
          v-for="p in quickPresets"
          :key="p.providerType"
          type="button"
          class="pv-quick-chip"
          @click="openFormWithPreset(p)"
        >
          <ProviderIcon :provider-type="p.providerType" :base-url="p.baseUrl" :name="p.name" :size="20" />
          <span>{{ shortPresetLabel(p) }}</span>
        </button>
        <button type="button" class="pv-quick-chip more" @click="openPicker">
          <ProviderIcon provider-type="custom" :size="20" />
          <span>全部厂商 / 自定义…</span>
        </button>
      </div>
    </div>

    <!-- 已配置供应商卡片列表 -->
    <div v-if="loading" class="pv-state-box">正在加载模型供应商配置…</div>

    <div v-else-if="!providers.length" class="pv-empty-card">
      <div class="pv-empty-ico">
        <ProviderIcon provider-type="custom" :size="44" />
      </div>
      <h3>尚未配置任何大模型供应商</h3>
      <p>
        系统不绑定固定厂商，也不预设空白占位记录。你可以点击上方快捷厂商或下方按钮，自由接入
        DeepSeek、通义千问、Kimi、OpenAI、OneAPI/NewAPI 中转站或本地 Ollama。
      </p>
      <div class="pv-empty-acts">
        <button type="button" class="wx-btn p" @click="openPicker">＋ 选择模型供应商</button>
        <button type="button" class="wx-btn" @click="openFormWithPreset(customPreset)">直接接入自定义 OpenAI 兼容 API</button>
      </div>
    </div>

    <div v-else class="pv-card-grid">
      <article
        v-for="item in providers"
        :key="item.id"
        class="pv-card"
        :class="{ 'is-default': item.isDefault, 'is-disabled': !item.enabled }"
      >
        <div class="pv-card-top">
          <ProviderIcon
            :provider-type="item.providerType"
            :base-url="item.baseUrl"
            :name="item.name"
            :size="38"
          />
          <div class="pv-card-titlewrap">
            <div class="pv-card-title-row">
              <h3 :title="item.name">{{ item.name }}</h3>
              <span v-if="item.isDefault" class="pv-badge def">★ 系统默认</span>
              <span v-if="!item.enabled" class="pv-badge off">已停用</span>
              <span class="pv-badge type">{{ item.providerType }}</span>
            </div>
            <div class="pv-card-url" :title="resolvedEndpointPreview(item.baseUrl, item.completionsPath)">
              {{ item.baseUrl }}<span class="pv-card-path">{{ item.completionsPath }}</span>
            </div>
          </div>
        </div>

        <div class="pv-card-meta">
          <div class="pv-key-row">
            <span class="pv-meta-k">API Key</span>
            <span v-if="item.hasApiKey" class="pv-key-pill ok">
              <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5">
                <rect x="3.5" y="7" width="9" height="6.5" rx="1.5" />
                <path d="M5.5 7V5.2a2.5 2.5 0 0 1 5 0V7" />
              </svg>
              <code>{{ item.apiKeyMask }}</code>
            </span>
            <span v-else-if="isLocalProvider(item)" class="pv-key-pill local">
              无需密钥（本地 / 无鉴权）
            </span>
            <span v-else class="pv-key-pill warn">
              未配置密钥
            </span>
          </div>
        </div>

        <!-- 模型标签列表（点击任意模型设为该供应商默认模型） -->
        <div class="pv-models-box">
          <div class="pv-models-hd">
            <span>可用模型（{{ item.models.length }}）</span>
            <small v-if="item.models.length > 1">点击标签切换默认模型</small>
          </div>
          <div v-if="!item.models.length" class="pv-models-empty">尚未添加模型，请点击编辑添加</div>
          <div v-else class="pv-model-tags">
            <button
              v-for="m in item.models"
              :key="m"
              type="button"
              class="pv-mtag"
              :class="{ on: m === item.defaultModel }"
              :title="m === item.defaultModel ? '当前默认模型' : '点击设为该供应商默认模型'"
              @click="quickSetProviderDefaultModel(item, m)"
            >
              <span v-if="m === item.defaultModel" class="pv-star">★</span>
              <span>{{ m }}</span>
            </button>
          </div>
        </div>

        <!-- 连通性测试反馈条 -->
        <div v-if="testResults[item.id]" class="pv-test-banner" :class="testResults[item.id].ok ? 'ok' : 'bad'">
          <span class="pv-test-dot"></span>
          <span class="pv-test-txt">
            <template v-if="testResults[item.id].ok">
              连通正常 · <b>{{ testResults[item.id].model }}</b> · {{ testResults[item.id].latencyMs }} ms
            </template>
            <template v-else>
              {{ testResults[item.id].message }}（{{ testResults[item.id].latencyMs }} ms）
            </template>
          </span>
        </div>

        <!-- 卡片底部操作区 -->
        <div class="pv-card-foot">
          <button
            type="button"
            class="pv-act-btn test"
            :disabled="testingId === item.id || !item.models.length"
            @click="runTest(item)"
          >
            {{ testingId === item.id ? '探活中…' : '测试连通' }}
          </button>
          <button
            v-if="item.enabled && !item.isDefault"
            type="button"
            class="pv-act-btn"
            @click="makeSystemDefault(item)"
          >
            设为默认
          </button>
          <button type="button" class="pv-act-btn" @click="toggleEnabled(item)">
            {{ item.enabled ? '停用' : '启用' }}
          </button>
          <div class="pv-card-foot-r">
            <button type="button" class="pv-act-link" @click="openEdit(item)">编辑</button>
            <button type="button" class="pv-act-link danger" @click="askDelete(item)">删除</button>
          </div>
        </div>
      </article>
    </div>

    <div class="wx-note">
      本页仅管理 <b>RAG 回答输出模型（对话生成）</b>，切换供应商或模型<b>不会改动底层向量（Embedding）模型，已有知识库向量切片无需重建</b>。所有 API Key 均在服务端经 AES-256-GCM 加密落库，前端仅展示脱敏掩码。
    </div>

    <!-- 两步式弹窗：第一步选择厂商 / 第二步配置表单 -->
    <Teleport to="body">
      <div v-if="modalOpen" class="wx-mask" @click.self="closeModal">
        <!-- 第一步：选择模型供应商弹窗 -->
        <div v-if="modalStep === 'pick'" class="wx-dialog pv-modal-pick">
          <div class="wx-dh">
            <span>选择模型供应商</span>
            <span class="pv-step-tag">第 1 / 2 步</span>
            <span class="x" @click="closeModal">×</span>
          </div>
          <div class="wx-db pv-pick-body">
            <!-- 实时搜索框 -->
            <div class="pv-search-box">
              <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5">
                <circle cx="7" cy="7" r="4.6" />
                <path d="M10.5 10.5L13.8 13.8" stroke-linecap="round" />
              </svg>
              <input
                ref="searchInputRef"
                v-model="presetKw"
                placeholder="搜索厂商名称、英文标识或域名（如 DeepSeek、qwen、moonshot、ollama）…"
              />
              <button v-if="presetKw" type="button" class="pv-search-clear" @click="presetKw = ''">×</button>
            </div>

            <!-- 分类筛选胶囊（带数量统计） -->
            <div class="pv-cat-pills" role="tablist" aria-label="厂商分类筛选">
              <button
                v-for="cat in categoryTabs"
                :key="cat.key"
                type="button"
                class="pv-cat-pill"
                :class="{ on: presetCat === cat.key }"
                @click="presetCat = cat.key"
              >
                <span>{{ cat.label }}</span>
                <em>{{ cat.count }}</em>
              </button>
            </div>

            <!-- 两列预置厂商网格 -->
            <div v-if="filteredStandardPresets.length" class="pv-preset-grid">
              <button
                v-for="p in filteredStandardPresets"
                :key="p.providerType"
                type="button"
                class="pv-preset-card"
                @click="choosePreset(p)"
              >
                <ProviderIcon :provider-type="p.providerType" :base-url="p.baseUrl" :name="p.name" :size="36" />
                <div class="pv-preset-info">
                  <div class="pv-preset-name">{{ p.name }}</div>
                  <div class="pv-preset-domain">{{ p.domain }}</div>
                  <div class="pv-preset-desc">{{ p.description }}</div>
                </div>
                <span class="pv-preset-arr">→</span>
              </button>
            </div>

            <!-- 末尾虚线卡片：自定义 OpenAI 兼容 -->
            <button
              v-if="showCustomPresetCard"
              type="button"
              class="pv-custom-card"
              @click="choosePreset(customPreset)"
            >
              <ProviderIcon provider-type="custom" :size="36" />
              <div class="pv-preset-info">
                <div class="pv-preset-name">自定义 OpenAI 兼容</div>
                <div class="pv-preset-desc">
                  未在上方找到你的供应商？自由接入 OneAPI、NewAPI 中转站、vLLM 或任意 OpenAI 兼容接口
                </div>
              </div>
              <span class="pv-preset-arr">配置 →</span>
            </button>

            <div v-if="!filteredStandardPresets.length && !showCustomPresetCard" class="pv-pick-empty">
              未匹配到厂商，你可以直接点击下方按钮接入自定义 OpenAI 兼容 API。
              <button type="button" class="wx-btn" style="margin-top: 10px" @click="choosePreset(customPreset)">
                使用自定义 OpenAI 兼容
              </button>
            </div>
          </div>
          <div class="wx-df">
            <button type="button" class="wx-btn" @click="closeModal">取消</button>
          </div>
        </div>

        <!-- 第二步：配置供应商表单 -->
        <div v-else class="wx-dialog pv-modal-form">
          <div class="wx-dh">
            <span>{{ editing ? '编辑模型供应商' : '配置模型供应商' }}</span>
            <span v-if="!editing" class="pv-step-tag">第 2 / 2 步</span>
            <span class="x" @click="closeModal">×</span>
          </div>

          <div class="wx-db pv-form-body">
            <!-- 顶部品牌横幅 + 新建时一键返回第一步 -->
            <div class="pv-form-banner">
              <ProviderIcon
                :provider-type="form.providerType"
                :base-url="form.baseUrl"
                :name="form.name"
                :size="38"
              />
              <div class="pv-banner-info">
                <b>{{ selectedPreset?.name || form.name || '自定义 OpenAI 兼容' }}</b>
                <span>{{ selectedPreset?.description || '支持标准 OpenAI 协议对话端点，系统将自动识别图标' }}</span>
              </div>
              <button
                v-if="!editing"
                type="button"
                class="pv-back-step"
                @click="modalStep = 'pick'"
              >
                ← 更换厂商
              </button>
            </div>

            <div class="pv-form-row2">
              <div class="wx-field">
                <label>供应商名称 <em>*</em></label>
                <input v-model="form.name" maxlength="100" placeholder="例如：DeepSeek 官方 / 校内 Ollama" />
              </div>
              <div class="wx-field">
                <label>标识类型（providerType）</label>
                <input v-model="form.providerType" maxlength="50" placeholder="如 deepseek / qwen / custom" />
              </div>
            </div>

            <div class="pv-form-row2">
              <div class="wx-field pv-col-wide">
                <label>API Base URL <em>*</em></label>
                <input
                  v-model="form.baseUrl"
                  maxlength="500"
                  placeholder="如 https://api.deepseek.com 或 http://127.0.0.1:11434"
                />
              </div>
              <div class="wx-field">
                <label>Completions 路径</label>
                <input
                  v-model="form.completionsPath"
                  maxlength="200"
                  placeholder="/v1/chat/completions"
                />
              </div>
            </div>
            <div v-if="form.baseUrl.trim()" class="pv-url-preview">
              完整对话端点：<code>{{ resolvedEndpointPreview(form.baseUrl, form.completionsPath) }}</code>
            </div>

            <div class="wx-field">
              <label>
                API Key
                <span v-if="isFormKeyOptional" class="pv-lbl-hint">（本地模型或免鉴权网关可留空）</span>
                <span v-else-if="editing && editing.hasApiKey" class="pv-lbl-hint">（已配置 <code>{{ editing.apiKeyMask }}</code>，留空保持原密钥不变）</span>
              </label>
              <div class="pv-secret-wrap">
                <input
                  v-model="form.apiKey"
                  :type="showApiKey ? 'text' : 'password'"
                  autocomplete="new-password"
                  :placeholder="apiKeyPlaceholder"
                />
                <button
                  type="button"
                  class="pv-eye-btn"
                  :title="showApiKey ? '隐藏密钥' : '显示密钥'"
                  @click="showApiKey = !showApiKey"
                >
                  {{ showApiKey ? '隐藏' : '显示' }}
                </button>
              </div>
            </div>

            <!-- 交互式多模型管理 -->
            <div class="pv-models-editor">
              <div class="pv-models-editor-hd">
                <label>可用模型列表（点击标签设为默认模型 ★）</label>
                <button
                  type="button"
                  class="pv-fetch-btn"
                  :disabled="fetchingModels || !form.baseUrl.trim()"
                  @click="doFetchModels"
                >
                  <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5">
                    <path d="M13.2 8a5.2 5.2 0 1 1-1.4-3.6M13.2 2.8v2.6h-2.6" stroke-linecap="round" stroke-linejoin="round" />
                  </svg>
                  <span>{{ fetchingModels ? '正在拉取 /models…' : '自动拉取 /models' }}</span>
                </button>
              </div>

              <div class="pv-model-input-row">
                <input
                  v-model="modelDraft"
                  placeholder="输入模型 ID 回车添加，支持逗号/空格批量添加（如 deepseek-chat, deepseek-reasoner）"
                  @keydown.enter.prevent="commitModelDraft"
                />
                <button type="button" class="wx-btn" :disabled="!modelDraft.trim()" @click="commitModelDraft">
                  添加
                </button>
              </div>

              <div v-if="fetchNotice" class="pv-fetch-notice" :class="fetchNotice.type">
                {{ fetchNotice.text }}
              </div>

              <div v-if="!form.models.length" class="pv-tags-empty">
                暂无模型。你可以点击「自动拉取 /models」探测可用模型，或在上方输入任意模型 ID 回车添加。
              </div>
              <div v-else class="pv-edit-tags">
                <span
                  v-for="m in form.models"
                  :key="m"
                  class="pv-etag"
                  :class="{ on: m === form.defaultModel }"
                  :title="m === form.defaultModel ? '当前默认模型' : '点击设为默认模型'"
                  @click="form.defaultModel = m"
                >
                  <span v-if="m === form.defaultModel" class="pv-star">★</span>
                  <span class="pv-etag-txt">{{ m }}</span>
                  <button
                    type="button"
                    class="pv-etag-x"
                    title="移除该模型"
                    @click.stop="removeModelTag(m)"
                  >×</button>
                </span>
              </div>
            </div>

            <div class="pv-switches">
              <label class="wx-check">
                <input v-model="form.enabled" type="checkbox" />
                <span>启用此供应商</span>
              </label>
              <label class="wx-check">
                <input v-model="form.isDefault" type="checkbox" :disabled="!form.enabled" />
                <span>设为系统默认供应商</span>
              </label>
            </div>
          </div>

          <div class="wx-df">
            <button type="button" class="wx-btn" @click="closeModal">取消</button>
            <button type="button" class="wx-btn p" :disabled="saving" @click="save">
              {{ saving ? '保存中…' : (editing ? '保存修改' : '保存供应商') }}
            </button>
          </div>
        </div>
      </div>

      <!-- 删除确认弹窗 -->
      <div v-if="delTarget" class="wx-mask" @click.self="delTarget = null">
        <div class="wx-dialog" style="width: 430px">
          <div class="wx-dh">删除模型供应商<span class="x" @click="delTarget = null">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; color: #4A453E; line-height: 1.8">
              确认删除供应商 <b>「{{ delTarget.name }}」</b> 吗？加密存储的 API Key 将一并移除且不可恢复。
            </p>
          </div>
          <div class="wx-df">
            <button type="button" class="wx-btn" @click="delTarget = null">取消</button>
            <button type="button" class="wx-btn p pv-danger-btn" :disabled="saving" @click="confirmDelete">
              {{ saving ? '删除中…' : '确认删除' }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import ProviderIcon from '../ProviderIcon.vue'
import {
  listProviderPresets,
  listProviders,
  createProvider,
  updateProvider,
  deleteProvider,
  setDefaultProvider,
  fetchProviderModels,
  testProvider
} from '../../api/provider'
import { admin } from '../../composables/useAdmin'

const presets = ref([])
const providers = ref([])
const loading = ref(false)
const saving = ref(false)
const testingId = ref(null)
const testResults = ref({})

// 两步式弹窗状态
const modalOpen = ref(false)
const modalStep = ref('pick') // 'pick' | 'form'
const editing = ref(null)
const selectedPreset = ref(null)
const presetKw = ref('')
const presetCat = ref('all')
const searchInputRef = ref(null)

// 表单状态
const form = ref(emptyForm())
const showApiKey = ref(false)
const modelDraft = ref('')
const fetchingModels = ref(false)
const fetchNotice = ref(null)
const delTarget = ref(null)

function emptyForm() {
  return {
    name: '',
    providerType: 'custom',
    baseUrl: '',
    completionsPath: '/v1/chat/completions',
    apiKey: '',
    models: [],
    defaultModel: '',
    isDefault: false,
    enabled: true
  }
}

const customPreset = computed(() =>
  presets.value.find(p => p.providerType === 'custom') || {
    name: '自定义 OpenAI 兼容',
    providerType: 'custom',
    category: 'custom',
    categoryLabel: '自定义',
    domain: 'OneAPI / NewAPI / 任意兼容接口',
    description: '接入 OneAPI、NewAPI 中转站或私有部署网关',
    baseUrl: '',
    completionsPath: '/v1/chat/completions',
    defaultModel: '',
    models: [],
    requiresApiKey: false
  }
)

const quickPresets = computed(() =>
  presets.value
    .filter(p => Number(p.quickOrder) > 0)
    .sort((a, b) => a.quickOrder - b.quickOrder)
)

const activeDefaultSummary = computed(() => {
  const enabled = providers.value.filter(p => p.enabled)
  if (!enabled.length) return null
  return enabled.find(p => p.isDefault) || enabled[0]
})

function shortPresetLabel(p) {
  if (p.providerType === 'qwen') return '通义千问'
  if (p.providerType === 'kimi') return 'Kimi'
  if (p.providerType === 'ollama') return 'Ollama'
  return p.name
}

const categoryTabs = computed(() => {
  const countOf = cat => presets.value.filter(p => p.category === cat).length
  return [
    { key: 'all', label: '全部', count: presets.value.length },
    { key: 'china', label: '国内厂商', count: countOf('china') },
    { key: 'global', label: '国际厂商', count: countOf('global') },
    { key: 'aggregator_local', label: '聚合与本地', count: countOf('aggregator_local') },
    { key: 'custom', label: '自定义', count: countOf('custom') }
  ]
})

function matchesPreset(p, kw) {
  if (!kw) return true
  const s = kw.toLowerCase()
  return (
    String(p.name || '').toLowerCase().includes(s) ||
    String(p.providerType || '').toLowerCase().includes(s) ||
    String(p.domain || '').toLowerCase().includes(s) ||
    String(p.description || '').toLowerCase().includes(s) ||
    String(p.baseUrl || '').toLowerCase().includes(s)
  )
}

const filteredStandardPresets = computed(() => {
  const kw = presetKw.value.trim()
  return presets.value.filter(p => {
    if (p.providerType === 'custom') return false
    if (presetCat.value !== 'all' && p.category !== presetCat.value) return false
    return matchesPreset(p, kw)
  })
})

const showCustomPresetCard = computed(() => {
  if (presetCat.value !== 'all' && presetCat.value !== 'custom') return false
  const kw = presetKw.value.trim()
  if (!kw) return true
  return matchesPreset(customPreset.value, kw) || /custom|openai|oneapi|newapi|中转|自定义/i.test(kw)
})

const isFormKeyOptional = computed(() => {
  const t = String(form.value.providerType || '').toLowerCase()
  const u = String(form.value.baseUrl || '').toLowerCase()
  return t === 'ollama' || /localhost|127\.0\.0\.1|\[::1\]/.test(u)
})

const apiKeyPlaceholder = computed(() => {
  if (editing.value && editing.value.hasApiKey) {
    return `留空保持原密钥不变（当前 ${editing.value.apiKeyMask}）`
  }
  if (isFormKeyOptional.value) {
    return '选填：本地 Ollama 或无鉴权网关可直接留空'
  }
  return '请输入 API Key（服务端 AES-256-GCM 加密落库）'
})

function isLocalProvider(item) {
  const t = String(item.providerType || '').toLowerCase()
  const u = String(item.baseUrl || '').toLowerCase()
  return t === 'ollama' || /localhost|127\.0\.0\.1|\[::1\]/.test(u)
}

function resolvedEndpointPreview(baseUrl, completionsPath) {
  const base = String(baseUrl || '').trim().replace(/\/+$/, '')
  let path = String(completionsPath || '/v1/chat/completions').trim() || '/v1/chat/completions'
  if (!path.startsWith('/')) path = '/' + path
  if (base.toLowerCase().endsWith('/v1') && path.toLowerCase().startsWith('/v1/')) {
    path = path.slice(3)
  }
  return base + path
}

async function loadAll() {
  loading.value = true
  try {
    const [presetList, providerList] = await Promise.all([
      listProviderPresets(),
      listProviders()
    ])
    presets.value = Array.isArray(presetList) ? presetList : []
    providers.value = Array.isArray(providerList) ? providerList : []
  } catch (e) {
    ElMessage.error(e.message || '加载供应商配置失败')
  } finally {
    loading.value = false
  }
}

function openPicker() {
  editing.value = null
  selectedPreset.value = null
  presetKw.value = ''
  presetCat.value = 'all'
  fetchNotice.value = null
  modelDraft.value = ''
  showApiKey.value = false
  modalStep.value = 'pick'
  modalOpen.value = true
  nextTick(() => searchInputRef.value?.focus())
}

function openFormWithPreset(preset) {
  editing.value = null
  choosePreset(preset)
  modalOpen.value = true
}

function choosePreset(preset) {
  selectedPreset.value = preset
  const models = Array.isArray(preset.models) ? [...preset.models] : []
  form.value = {
    name: preset.providerType === 'custom' ? '' : preset.name,
    providerType: preset.providerType || 'custom',
    baseUrl: preset.baseUrl || '',
    completionsPath: preset.completionsPath || '/v1/chat/completions',
    apiKey: '',
    models,
    defaultModel: preset.defaultModel || models[0] || '',
    isDefault: !providers.value.some(p => p.enabled),
    enabled: true
  }
  showApiKey.value = false
  modelDraft.value = ''
  fetchNotice.value = null
  modalStep.value = 'form'
}

function openEdit(item) {
  editing.value = item
  selectedPreset.value = presets.value.find(p => p.providerType === item.providerType) || null
  form.value = {
    name: item.name,
    providerType: item.providerType || 'custom',
    baseUrl: item.baseUrl || '',
    completionsPath: item.completionsPath || '/v1/chat/completions',
    apiKey: '',
    models: Array.isArray(item.models) ? [...item.models] : [],
    defaultModel: item.defaultModel || '',
    isDefault: !!item.isDefault,
    enabled: !!item.enabled
  }
  showApiKey.value = false
  modelDraft.value = ''
  fetchNotice.value = null
  modalStep.value = 'form'
  modalOpen.value = true
}

function closeModal() {
  modalOpen.value = false
}

function commitModelDraft() {
  const raw = modelDraft.value.trim()
  if (!raw) return
  const tokens = raw.split(/[\s,，;；\n]+/).map(s => s.trim()).filter(Boolean)
  let added = 0
  for (const m of tokens) {
    if (!form.value.models.includes(m)) {
      form.value.models.push(m)
      added++
    }
  }
  if (!form.value.defaultModel && form.value.models.length) {
    form.value.defaultModel = form.value.models[0]
  }
  modelDraft.value = ''
  if (added === 0 && tokens.length) {
    ElMessage.info('输入的模型已在列表中')
  }
}

function removeModelTag(modelId) {
  form.value.models = form.value.models.filter(m => m !== modelId)
  if (form.value.defaultModel === modelId) {
    form.value.defaultModel = form.value.models[0] || ''
  }
}

async function doFetchModels() {
  const baseUrl = form.value.baseUrl.trim()
  if (!baseUrl) {
    ElMessage.warning('请先填写 API Base URL')
    return
  }
  fetchingModels.value = true
  fetchNotice.value = null
  try {
    const res = await fetchProviderModels({
      baseUrl,
      apiKey: form.value.apiKey.trim(),
      providerId: editing.value?.id || null
    })
    const list = Array.isArray(res?.models) ? res.models : []
    if (res?.supported && list.length) {
      let added = 0
      for (const m of list) {
        if (!form.value.models.includes(m)) {
          form.value.models.push(m)
          added++
        }
      }
      if (!form.value.defaultModel && form.value.models.length) {
        form.value.defaultModel = form.value.models[0]
      }
      fetchNotice.value = {
        type: 'ok',
        text: `已自动拉取 ${list.length} 个模型（新增合并 ${added} 个），点击下方任意标签可设为默认模型。`
      }
    } else {
      fetchNotice.value = {
        type: 'warn',
        text: res?.message || '该供应商暂不支持自动拉取 /models，请直接在上方输入框手动输入模型 ID 回车添加。'
      }
    }
  } catch (e) {
    fetchNotice.value = {
      type: 'warn',
      text: e.message || '自动拉取失败，请在上方输入框手动输入模型 ID。'
    }
  } finally {
    fetchingModels.value = false
  }
}

async function save() {
  if (modelDraft.value.trim()) {
    commitModelDraft()
  }
  if (!form.value.name.trim()) {
    return ElMessage.warning('请填写供应商名称')
  }
  if (!form.value.baseUrl.trim()) {
    return ElMessage.warning('请填写 API Base URL')
  }
  saving.value = true
  try {
    const payload = {
      name: form.value.name.trim(),
      providerType: (form.value.providerType || 'custom').trim(),
      baseUrl: form.value.baseUrl.trim(),
      completionsPath: (form.value.completionsPath || '/v1/chat/completions').trim(),
      apiKey: form.value.apiKey.trim() || null,
      models: [...form.value.models],
      defaultModel: form.value.defaultModel || form.value.models[0] || '',
      isDefault: form.value.enabled ? !!form.value.isDefault : false,
      enabled: !!form.value.enabled
    }
    if (editing.value) {
      await updateProvider(editing.value.id, payload)
      ElMessage.success('供应商配置已更新')
    } else {
      await createProvider(payload)
      ElMessage.success('供应商已添加')
    }
    modalOpen.value = false
    await loadAll()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function quickSetProviderDefaultModel(item, modelId) {
  if (item.defaultModel === modelId) return
  try {
    await updateProvider(item.id, { defaultModel: modelId })
    item.defaultModel = modelId
    ElMessage.success(`已将 ${modelId} 设为「${item.name}」的默认模型`)
  } catch (e) {
    ElMessage.error(e.message || '切换默认模型失败')
  }
}

async function makeSystemDefault(item) {
  try {
    await setDefaultProvider(item.id)
    ElMessage.success(`已将「${item.name}」设为系统默认供应商`)
    await loadAll()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function toggleEnabled(item) {
  try {
    await updateProvider(item.id, { enabled: !item.enabled })
    ElMessage.success(item.enabled ? `已停用「${item.name}」` : `已启用「${item.name}」`)
    await loadAll()
  } catch (e) {
    ElMessage.error(e.message || '状态切换失败')
  }
}

async function runTest(item) {
  testingId.value = item.id
  try {
    const res = await testProvider(item.id, item.defaultModel || item.models[0])
    testResults.value = { ...testResults.value, [item.id]: res }
    if (res?.ok) {
      ElMessage.success(`${item.name} 连通正常（${res.model} · ${res.latencyMs}ms）`)
    } else {
      ElMessage.warning(res?.message || '连通性测试未通过')
    }
  } catch (e) {
    testResults.value = {
      ...testResults.value,
      [item.id]: { ok: false, latencyMs: 0, message: e.message || '测试请求失败' }
    }
    ElMessage.error(e.message || '测试请求失败')
  } finally {
    testingId.value = null
  }
}

function askDelete(item) {
  delTarget.value = item
}

async function confirmDelete() {
  if (!delTarget.value) return
  saving.value = true
  try {
    await deleteProvider(delTarget.value.id)
    const removedId = delTarget.value.id
    delTarget.value = null
    const next = { ...testResults.value }
    delete next[removedId]
    testResults.value = next
    ElMessage.success('已删除供应商')
    await loadAll()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  } finally {
    saving.value = false
  }
}

watch(
  () => admin.providerOpenAdd,
  val => {
    if (val) {
      admin.providerOpenAdd = false
      openPicker()
    }
  }
)

onMounted(async () => {
  await loadAll()
  const params = new URLSearchParams(location.search)
  if (params.get('action') === 'add' || admin.providerOpenAdd) {
    admin.providerOpenAdd = false
    openPicker()
  }
})
</script>

<style scoped>
.pv-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.pv-head {
  margin-bottom: 0;
  justify-content: space-between;
  flex-wrap: wrap;
}
.pv-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pv-default-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: #5C4631;
  background: #FAF3EA;
  border: 1px solid #EBDAC5;
  padding: 3px 10px 3px 5px;
  border-radius: 999px;
}
.pv-default-pill b {
  color: #8A4A20;
  font-weight: 600;
}
.pv-default-pill.empty {
  padding: 3px 10px;
  color: #8A8275;
  background: #F4F1EA;
  border-color: #E6E0D5;
}
.pv-add-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
}

/* 顶部快捷条 */
.pv-quickbar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  background: var(--wx-s1);
  border: 1px solid var(--wx-line);
  border-radius: 10px;
  flex-wrap: wrap;
}
.pv-quick-lbl {
  font-size: 11.5px;
  color: var(--wx-ink3);
  font-weight: 500;
  flex-shrink: 0;
}
.pv-quick-list {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  flex: 1;
}
.pv-quick-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 11px 5px 6px;
  border-radius: 8px;
  border: 1px solid var(--wx-line);
  background: #FCFBF7;
  color: #3A3630;
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: border-color .15s, background .15s, transform .12s;
}
.pv-quick-chip:hover {
  border-color: #D4BFA6;
  background: #FAF4EC;
  color: #8A4A20;
  transform: translateY(-1px);
}
.pv-quick-chip.more {
  border-style: dashed;
  color: #6E6961;
  background: #FFFFFF;
}
.pv-quick-chip.more:hover {
  border-color: var(--wx-acc);
  color: var(--wx-accd);
}

/* 空状态 */
.pv-state-box {
  padding: 48px 20px;
  text-align: center;
  color: var(--wx-ink3);
  font-size: 12.5px;
  background: var(--wx-s1);
  border: 1px solid var(--wx-line);
  border-radius: 12px;
}
.pv-empty-card {
  background: var(--wx-s1);
  border: 1px dashed #DDD5C7;
  border-radius: 12px;
  padding: 42px 24px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.pv-empty-card h3 {
  font-size: 15px;
  font-weight: 600;
  color: #2F2B26;
  margin-top: 4px;
}
.pv-empty-card p {
  max-width: 500px;
  font-size: 12.5px;
  line-height: 1.8;
  color: var(--wx-ink2);
}
.pv-empty-acts {
  display: flex;
  gap: 10px;
  margin-top: 6px;
  flex-wrap: wrap;
  justify-content: center;
}

/* 供应商卡片网格 */
.pv-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(400px, 1fr));
  gap: 14px;
}
.pv-card {
  background: var(--wx-s1);
  border: 1px solid var(--wx-line);
  border-radius: 12px;
  padding: 16px 18px 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  transition: border-color .16s, box-shadow .16s;
}
.pv-card:hover {
  border-color: #DCD3C4;
  box-shadow: 0 4px 16px rgba(30, 22, 14, 0.05);
}
.pv-card.is-default {
  border-color: #DEC3A4;
  background: linear-gradient(180deg, #FFFDF9 0%, #FFFFFF 36%);
}
.pv-card.is-disabled {
  opacity: 0.72;
}

.pv-card-top {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.pv-card-titlewrap {
  flex: 1;
  min-width: 0;
}
.pv-card-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.pv-card-title-row h3 {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--wx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 220px;
}
.pv-badge {
  font-size: 10.5px;
  padding: 1.5px 7px;
  border-radius: 4px;
  font-weight: 500;
}
.pv-badge.def {
  color: #8A4A20;
  background: #F6E6D4;
}
.pv-badge.off {
  color: #8A8275;
  background: #EFECE6;
}
.pv-badge.type {
  color: #7D766B;
  background: #F4F1EA;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.pv-card-url {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--wx-ink2);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-card-path {
  color: var(--wx-ink3);
}

.pv-card-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  background: #FAF8F3;
  border: 1px solid var(--wx-line2);
  border-radius: 8px;
}
.pv-key-row {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.pv-meta-k {
  font-size: 11px;
  color: var(--wx-ink3);
  flex-shrink: 0;
}
.pv-key-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 5px;
}
.pv-key-pill svg {
  width: 12px;
  height: 12px;
  flex-shrink: 0;
}
.pv-key-pill code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
}
.pv-key-pill.ok {
  color: #3D6B44;
  background: #EAF2E8;
}
.pv-key-pill.local {
  color: #3E5D7A;
  background: #EAF1F7;
}
.pv-key-pill.warn {
  color: #8A6A1E;
  background: #F8F0DC;
}

/* 模型标签展示 */
.pv-models-box {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.pv-models-hd {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
  color: var(--wx-ink3);
}
.pv-models-hd small {
  font-size: 10.5px;
  color: #A8A095;
}
.pv-models-empty {
  font-size: 11.5px;
  color: var(--wx-ink3);
  font-style: italic;
}
.pv-model-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.pv-mtag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 6px;
  border: 1px solid var(--wx-line);
  background: #FCFAF6;
  color: #4A453E;
  font-size: 11.5px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  cursor: pointer;
  transition: all .14s;
}
.pv-mtag:hover {
  border-color: #D5BFA4;
  background: #FAF3EA;
  color: #8A4A20;
}
.pv-mtag.on {
  border-color: #DFBC94;
  background: #F7E8D6;
  color: #8A4A20;
  font-weight: 600;
}
.pv-star {
  color: #C46B24;
  font-size: 11px;
}

/* 测试结果条 */
.pv-test-banner {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 10px;
  border-radius: 7px;
  font-size: 11.5px;
  line-height: 1.5;
}
.pv-test-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}
.pv-test-banner.ok {
  background: #EDF5EB;
  color: #355E3B;
  border: 1px solid #D4E6D1;
}
.pv-test-banner.ok .pv-test-dot {
  background: #4F8A56;
}
.pv-test-banner.bad {
  background: #FDF0EC;
  color: #9B3F2A;
  border: 1px solid #F3D4CA;
}
.pv-test-banner.bad .pv-test-dot {
  background: #C0553D;
}

/* 卡片操作栏 */
.pv-card-foot {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--wx-line2);
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}
.pv-act-btn {
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid var(--wx-line);
  background: #FFFFFF;
  color: #4A453E;
  font-size: 11.5px;
  font-family: inherit;
  cursor: pointer;
  transition: all .14s;
}
.pv-act-btn:hover:not(:disabled) {
  border-color: #D2C4B0;
  background: #FAF6F0;
  color: #2F2B26;
}
.pv-act-btn.test {
  border-color: #E3D0BA;
  background: #FDF7F0;
  color: #8A4A20;
  font-weight: 500;
}
.pv-act-btn.test:hover:not(:disabled) {
  background: #F6E9DA;
  border-color: #CEAE8B;
}
.pv-act-btn:disabled {
  opacity: 0.48;
  cursor: not-allowed;
}
.pv-card-foot-r {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
}
.pv-act-link {
  border: none;
  background: transparent;
  padding: 2px 4px;
  font-size: 12px;
  font-family: inherit;
  color: var(--wx-accd);
  cursor: pointer;
}
.pv-act-link:hover {
  text-decoration: underline;
}
.pv-act-link.danger {
  color: #A8432B;
}

/* 第一步弹窗：选择供应商 */
.pv-modal-pick {
  width: 680px;
  max-width: 94vw;
}
.pv-modal-form {
  width: 620px;
  max-width: 94vw;
}
.pv-step-tag {
  font-size: 11px;
  font-weight: 500;
  color: #8A4A20;
  background: #F7EEE4;
  padding: 2px 8px;
  border-radius: 999px;
}
.pv-pick-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 70vh;
}
.pv-search-box {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid var(--wx-line);
  border-radius: 8px;
  background: #FCFBF7;
  padding: 0 11px;
  height: 36px;
}
.pv-search-box:focus-within {
  border-color: #D2BFA6;
  background: #FFFFFF;
}
.pv-search-box svg {
  width: 14px;
  height: 14px;
  color: var(--wx-ink3);
  flex-shrink: 0;
}
.pv-search-box input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-size: 12.5px;
  color: var(--wx-ink);
  font-family: inherit;
}
.pv-search-clear {
  border: none;
  background: transparent;
  color: var(--wx-ink3);
  font-size: 16px;
  cursor: pointer;
  line-height: 1;
}

.pv-cat-pills {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.pv-cat-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 11px;
  border-radius: 999px;
  border: 1px solid var(--wx-line);
  background: #FFFFFF;
  color: #5C554B;
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: all .14s;
}
.pv-cat-pill em {
  font-style: normal;
  font-size: 10.5px;
  color: var(--wx-ink3);
}
.pv-cat-pill:hover {
  border-color: #D4C5B0;
  background: #FAF7F1;
}
.pv-cat-pill.on {
  border-color: #DFC09C;
  background: #F7ECE0;
  color: #8A4A20;
  font-weight: 600;
}
.pv-cat-pill.on em {
  color: #9E5626;
}

.pv-preset-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}
.pv-preset-card {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 11px 12px;
  border-radius: 10px;
  border: 1px solid var(--wx-line);
  background: #FFFFFF;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: border-color .14s, background .14s, transform .12s;
}
.pv-preset-card:hover {
  border-color: #D6B997;
  background: #FDF9F4;
  transform: translateY(-1px);
}
.pv-preset-info {
  flex: 1;
  min-width: 0;
}
.pv-preset-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--wx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-preset-domain {
  font-size: 10.5px;
  color: var(--wx-ink3);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  margin-top: 2px;
}
.pv-preset-desc {
  font-size: 11px;
  color: var(--wx-ink2);
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pv-preset-arr {
  font-size: 12px;
  color: #B4A796;
  flex-shrink: 0;
}
.pv-preset-card:hover .pv-preset-arr {
  color: var(--wx-accd);
}

.pv-custom-card {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1.5px dashed #D6C8B4;
  background: #FCF9F3;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: border-color .15s, background .15s;
}
.pv-custom-card:hover {
  border-color: var(--wx-acc);
  background: #FAF1E6;
}
.pv-custom-card .pv-preset-desc {
  white-space: normal;
  line-height: 1.5;
}
.pv-pick-empty {
  padding: 28px 16px;
  text-align: center;
  font-size: 12px;
  color: var(--wx-ink3);
}

/* 第二步弹窗：配置表单 */
.pv-form-body {
  max-height: 70vh;
}
.pv-form-banner {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 13px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: #FAF7F1;
  border: 1px solid #EAE2D5;
}
.pv-banner-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pv-banner-info b {
  font-size: 13.5px;
  color: var(--wx-ink);
}
.pv-banner-info span {
  font-size: 11.5px;
  color: var(--wx-ink2);
}
.pv-back-step {
  flex-shrink: 0;
  border: 1px solid #DECBB4;
  background: #FFFFFF;
  color: #8A4A20;
  font-size: 11.5px;
  font-family: inherit;
  padding: 5px 10px;
  border-radius: 7px;
  cursor: pointer;
  transition: background .14s;
}
.pv-back-step:hover {
  background: #F7ECE0;
}

.pv-form-row2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.pv-form-row2 .pv-col-wide {
  grid-column: span 1;
}
.wx-field label em {
  font-style: normal;
  color: var(--wx-red);
}
.pv-lbl-hint {
  color: var(--wx-ink3);
  font-weight: 400;
}
.pv-lbl-hint code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: #5C554B;
}
.pv-url-preview {
  margin: -6px 0 12px;
  font-size: 11px;
  color: var(--wx-ink3);
}
.pv-url-preview code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: #5F5447;
  background: #F4F0E8;
  padding: 1px 6px;
  border-radius: 4px;
}

.pv-secret-wrap {
  display: flex;
  gap: 6px;
}
.pv-secret-wrap input {
  flex: 1;
}
.pv-eye-btn {
  flex-shrink: 0;
  padding: 0 11px;
  border-radius: 7px;
  border: 1px solid var(--wx-line);
  background: #FFFFFF;
  color: #5C554B;
  font-size: 11.5px;
  font-family: inherit;
  cursor: pointer;
}
.pv-eye-btn:hover {
  border-color: #D4C5B0;
  background: #FAF7F1;
}

/* 交互式多模型管理 */
.pv-models-editor {
  border: 1px solid var(--wx-line);
  border-radius: 9px;
  padding: 12px;
  background: #FCFAF6;
  margin-bottom: 12px;
}
.pv-models-editor-hd {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.pv-models-editor-hd label {
  font-size: 11.5px;
  color: #5C554B;
  font-weight: 500;
}
.pv-fetch-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid #DFC5A8;
  background: #FFFFFF;
  color: #8A4A20;
  font-size: 11.5px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
  transition: all .14s;
}
.pv-fetch-btn svg {
  width: 13px;
  height: 13px;
}
.pv-fetch-btn:hover:not(:disabled) {
  background: #F7ECE0;
  border-color: #CFA87E;
}
.pv-fetch-btn:disabled {
  opacity: 0.48;
  cursor: not-allowed;
}

.pv-model-input-row {
  display: flex;
  gap: 7px;
}
.pv-model-input-row input {
  flex: 1;
  border: 1px solid var(--wx-line);
  border-radius: 7px;
  padding: 7px 10px;
  font-size: 12px;
  font-family: inherit;
  color: var(--wx-ink);
  background: #FFFFFF;
  outline: none;
}
.pv-model-input-row input:focus {
  border-color: #D2BFA6;
}
.pv-fetch-notice {
  margin-top: 8px;
  padding: 7px 10px;
  border-radius: 6px;
  font-size: 11.5px;
  line-height: 1.5;
}
.pv-fetch-notice.ok {
  background: #ECF4EA;
  color: #38633E;
  border: 1px solid #D2E5CF;
}
.pv-fetch-notice.warn {
  background: #FBF4E4;
  color: #825E18;
  border: 1px solid #EEDCA9;
}

.pv-tags-empty {
  margin-top: 10px;
  font-size: 11.5px;
  color: var(--wx-ink3);
  line-height: 1.6;
}
.pv-edit-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
  max-height: 148px;
  overflow-y: auto;
}
.pv-etag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 7px 4px 9px;
  border-radius: 6px;
  border: 1px solid var(--wx-line);
  background: #FFFFFF;
  color: #3F3A33;
  font-size: 11.5px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  cursor: pointer;
  transition: all .14s;
}
.pv-etag:hover {
  border-color: #D6B997;
  background: #FAF3EA;
}
.pv-etag.on {
  border-color: #DFB98E;
  background: #F7E8D6;
  color: #8A4A20;
  font-weight: 600;
}
.pv-etag-x {
  border: none;
  background: transparent;
  color: #9C958B;
  font-size: 14px;
  line-height: 1;
  padding: 0 2px;
  cursor: pointer;
  border-radius: 3px;
}
.pv-etag-x:hover {
  background: rgba(27, 25, 22, 0.08);
  color: #9B3F2A;
}

.pv-switches {
  display: flex;
  align-items: center;
  gap: 20px;
  padding-top: 2px;
}
.pv-danger-btn {
  background: #B8422C;
  border-color: #B8422C;
}
.pv-danger-btn:hover {
  background: #9E3622;
}

@media (max-width: 720px) {
  .pv-preset-grid,
  .pv-form-row2 {
    grid-template-columns: 1fr;
  }
  .pv-card-grid {
    grid-template-columns: 1fr;
  }
}
</style>
