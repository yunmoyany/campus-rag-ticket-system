<template>
  <div class="wx-scroll" ref="scrollEl">
    <div v-if="!session || !session.msgs.length" class="wx-empty">
      <img class="wx-hero" src="/zhixiaoyuan-brand.png" alt="知校园" />
      <h2>今天想了解什么？</h2>
      <p>答案会附上出处，答不上来的会转给人工</p>
      <div class="wx-sugs">
        <button v-for="q in suggestions" :key="q" class="wx-sug" @click="$emit('ask', q)">{{ q }}</button>
      </div>
    </div>

    <template v-else>
      <template v-for="(m, i) in session.msgs" :key="i">
        <div v-if="m.role === 'user'" class="wx-q">
          <div class="wx-qb">{{ m.text }}</div>
        </div>

        <template v-else>
          <div class="wx-a">
            <div class="wx-who">
              <img class="wx-avatar" src="/zhixiaoyuan-brand.png" alt="" />
              知校园助手
              <span v-if="m.role === 'ai' && m.usedModel" class="wx-chip-model" :title="m.usedProviderName || m.usedModel">{{ m.usedModel }}</span>
              <span v-if="m.role === 'ai' && sourceCount(m)" class="wx-chip">来源 {{ sourceCount(m) }}</span>
            </div>
            <span v-if="isStreaming(m)">{{ m.shown }}<i class="wx-caret"></i></span>
            <div v-else class="wx-ans-md" v-html="formatAnswer(m)" @click="onAnswerClick($event, m)"></div>

            <template v-if="m.role === 'ai' && !isStreaming(m) && mapIntentOf(m)">
              <CampusMapCard
                v-if="mapIntentOf(m).mode === 'route' || expandedMaps[i]"
                :origin-id="mapIntentOf(m).originId"
                :target-id="mapIntentOf(m).targetId"
              />
              <button
                v-else
                type="button"
                class="wx-map-pill"
                @click="expandedMaps[i] = true"
              >
                <span class="wx-map-pill-dot"></span>
                <span>查看「{{ placeShort(mapIntentOf(m).targetId) }}」校园地图位置与步行路线 →</span>
              </button>
            </template>
          </div>

          <div v-if="m.role === 'ai' && m.mapGuideOnly && !sourceCount(m) && !isStreaming(m)" class="wx-lite">
            <span>校园静态地图指引 · 基于平面路网测算</span>
            <span class="go" @click="$emit('create-ticket', m)">对路线有疑问？提交工单 →</span>
          </div>

          <template v-if="m.role === 'ai' && sourceCount(m) && !isStreaming(m)">
            <div class="wx-cite" :class="{ fold: folded[i] }">
              <div class="wx-cith" @click="folded[i] = !folded[i]">
                <span>参考资料 · {{ sourceCount(m) }} 条</span>
                <span class="r">{{ folded[i] ? '展开 ⌄' : '收起 ⌃' }}</span>
              </div>
              <div v-for="(r, ri) in parsedRefsOf(m)" :key="ri" class="wx-citb" @click="openRef(r)">
                <span class="wx-ref-idx">{{ ri + 1 }}</span>
                <div class="wx-ref-main">
                  <div class="wx-fn-row">
                    <span class="wx-fn">{{ r.title }}</span>
                    <span v-if="r.site" class="wx-ref-pill">{{ r.site }}</span>
                    <span v-if="r.date" class="wx-ref-meta">{{ r.date }}</span>
                    <span v-if="r.pageNumber" class="wx-ref-meta">第 {{ r.pageNumber }} 页</span>
                  </div>
                  <div class="wx-snip">{{ r.body }}</div>
                </div>
              </div>
            </div>

            <div class="wx-lite">
              <span v-if="m.demo">离线演示 · 资料原文摘录，未调用大模型</span>
              <span v-else>回答依据 {{ sourceCount(m) }} 份校内资料</span>
              <span class="go" @click="$emit('create-ticket', m)">对答案有疑问？提交工单 →</span>
            </div>
          </template>

          <div v-if="m.role === 'refuse' && !isStreaming(m)" class="wx-esc">
            <div class="r1">
              <span>这个问题不在校内资料范围内，我不做猜测</span>
              <span class="rt">已自动转接人工</span>
            </div>
            <div class="r2">
              <span class="st">待处理</span>
              <span>工单 {{ m.ticketNo || fallbackNo }}</span>
              <span style="color: #8A8275">等待管理员回复</span>
              <span class="go" @click="$emit('tickets')">查看工单 →</span>
            </div>
          </div>
        </template>
      </template>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick } from 'vue'
import { kb, state, openSource } from '../../composables/useWorkspace'
import { detectMapIntent, getPlaceById } from '../../utils/campusMapRouter'
import CampusMapCard from './CampusMapCard.vue'

const props = defineProps({ session: { type: Object, default: null } })
defineEmits(['ask', 'tickets', 'create-ticket'])

const scrollEl = ref(null)
const folded = ref({})
const expandedMaps = ref({})

const suggestions = [
  '从东门怎么去图书馆？',
  '图书馆阅览区周末开放到几点？',
  '宿舍电费怎么充值？',
  '课程重修怎么报名？'
]

function mapIntentOf(m) {
  if (!m || m.error) return null
  return detectMapIntent(m.question || '', m.answer || m.text || '')
}

function placeShort(id) {
  return getPlaceById(id)?.shortName || id
}

const fallbackNo = computed(() => {
  const t = state.tickets.find(x => x.sessionId === props.session?.id)
  return t ? t.no : 'T-20261119-007'
})

const isStreaming = m => typeof m.shown === 'string'

const refsOf = m => (m.refs && m.refs.length ? m.refs : (m.key != null ? [{
  docName: kb[m.key].file, preview: kb[m.key].snip
}] : []))

const sourceCount = m => refsOf(m).length

function parseSnippet(raw, docName) {
  const text = String(raw || '').trim()
  const titleFallback = String(docName || '校内资料').replace(/\.(md|txt|pdf|docx?)$/i, '')
  if (!text) return { title: titleFallback, date: '', url: '', column: '', site: '', body: '该片段暂无正文预览' }

  let body = text
  const dateMatch = body.match(/发布：(\d{4}-\d{2}-\d{2})/)
  const date = dateMatch ? dateMatch[1] : ''
  const urlMatch = body.match(/来源：(https?:\/\/\S+)/)
  const url = urlMatch ? urlMatch[1] : ''
  const colMatch = body.match(/原栏目：([^/\n]+?)(?=\s*\/\s*站点：|\s|$)/)
  const column = colMatch ? colMatch[1].trim() : ''
  const siteMatch = body.match(/站点：([^\s/]+)/)
  const site = siteMatch ? siteMatch[1].trim() : ''

  // 剥离 "# 标题 发布：... / 来源：... 原栏目：... / 站点：xxx" 头部元信息
  if (/^#\s+/.test(body) && (dateMatch || urlMatch || siteMatch)) {
    body = body
      .replace(/^#\s+.+?(?=\s+发布：|\s+来源：|\s+原栏目：|\s+站点：|\n|$)/, '')
      .replace(/\s*发布：\d{4}-\d{2}-\d{2}/, '')
      .replace(/\s*\/?\s*来源：https?:\/\/\S+/, '')
      .replace(/\s*\/?\s*原栏目：[^/\n]+?(?=\s*\/\s*站点：|\s|$)/, '')
      .replace(/\s*\/?\s*站点：[^\s/]+/, '')
      .replace(/^\s*\/\s*/, '')
      .trim()
  }
  return { title: titleFallback, date, url, column, site, body: body || text }
}

const parsedRefsOf = m => refsOf(m).map(r => ({
  ...r,
  ...parseSnippet(r.preview, r.docName)
}))

function escapeHtml(s) {
  return String(s || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

function formatAnswer(m) {
  const raw = m.key != null ? kb[m.key].answer : (m.answer || m.text || '')
  return escapeHtml(raw)
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/\[来源:\s*(\d+)\]/g, '<button type="button" class="wx-ref-tag" data-ref="$1">来源 $1</button>')
}

function onAnswerClick(e, m) {
  const btn = e.target.closest?.('[data-ref]')
  if (!btn) return
  const idx = Number(btn.getAttribute('data-ref')) - 1
  const list = parsedRefsOf(m)
  if (list[idx]) openRef(list[idx])
}

function openRef(r) {
  const parsed = r.body ? r : { ...r, ...parseSnippet(r.preview, r.docName) }
  openSource({
    file: r.docName,
    size: r.pageNumber ? `第 ${r.pageNumber} 页` : '',
    date: parsed.date || '',
    url: parsed.url || '',
    site: parsed.site || '',
    column: parsed.column || '',
    hl: '',
    full: String(parsed.body || '该片段暂无正文预览').split(/\n+/).filter(Boolean)
  })
}

const COLORS = { txt: '#6E6961', pdf: '#B0442E', doc: '#8A5A2E', docx: '#8A5A2E', xlsx: '#4F7D4D' }
function fileColor(name) {
  const ext = String(name).split('.').pop().toLowerCase()
  return COLORS[ext] || '#6E6961'
}

const tick = computed(() => {
  const msgs = props.session?.msgs || []
  return msgs.length + '|' + msgs.map(m => m.shown ?? '').join('').length
})

watch(tick, () => {
  nextTick(() => {
    const el = scrollEl.value
    if (el) el.scrollTop = el.scrollHeight
  })
})
</script>

<style scoped>
.wx-map-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  margin-top: 8px;
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid #dfd6c3;
  background: #faf7f0;
  color: #2f6f5e;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.15s ease;
}

.wx-map-pill:hover {
  border-color: #2f6f5e;
  background: #edf5f1;
}

.wx-map-pill-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #c86d3b;
}

.wx-chip-model {
  font-size: 10.5px;
  color: #5C554B;
  background: #F4F1EA;
  border: 1px solid #E8E3D8;
  padding: 1px 6px;
  border-radius: 4px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
</style>
