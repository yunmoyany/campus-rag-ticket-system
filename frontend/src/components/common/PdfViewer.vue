<template>
  <div class="pdfv" :class="{ 'is-plain': plain }">
    <div v-if="!plain" class="pdfv-bar">
      <div class="pdfv-name">{{ title || 'PDF 原件' }}</div>
      <div class="pdfv-tools">
        <div class="pdfv-zoom">
          <button type="button" :disabled="zoom <= 0.5" title="缩小" @click="stepZoom(-0.15)">−</button>
          <span>{{ Math.round(effectiveScale * 100) }}%</span>
          <button type="button" :disabled="zoom >= 3" title="放大" @click="stepZoom(0.15)">＋</button>
        </div>
        <button type="button" class="pdfv-fit" :class="{ on: !manualZoom }" @click="resetFit">适应宽度</button>
        <a :href="src" target="_blank" rel="noopener" class="pdfv-open">
          <span>新窗口</span>
          <svg viewBox="0 0 14 14" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M5.5 3.5H3.5a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h6a1 1 0 0 0 1-1v-2" />
            <path d="M8 2.5h3.5V6M11.5 2.5L6.5 7.5" />
          </svg>
        </a>
      </div>
    </div>
    <div ref="scrollRef" class="pdfv-scroll">
      <div v-if="loading" class="pdfv-state">正在加载 PDF 原件…</div>
      <div v-else-if="error" class="pdfv-state err">{{ error }}</div>
      <div v-if="renderError" class="pdfv-state err">页面渲染失败：{{ renderError }}</div>
      <div
        v-for="p in pages"
        v-show="!loading && !error"
        :key="p.num"
        class="pdfv-page"
        :style="{ width: p.w + 'px', height: p.h + 'px' }"
      >
        <canvas :data-page="p.num"></canvas>
        <span class="pdfv-num">{{ p.num }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'

/** pdf.js 体积较大，按需加载，避免拖慢首屏 */
let pdfjsLib = null
async function ensureLib() {
  if (pdfjsLib) return pdfjsLib
  const [mod, worker] = await Promise.all([
    import('pdfjs-dist'),
    import('pdfjs-dist/build/pdf.worker.min.mjs?url')
  ])
  mod.GlobalWorkerOptions.workerSrc = worker.default
  pdfjsLib = mod
  return mod
}

const props = defineProps({
  src: { type: String, required: true },
  title: { type: String, default: '' },
  /** 去掉自带工具条（由外层提供标题时用） */
  plain: { type: Boolean, default: false }
})

const scrollRef = ref(null)
const loading = ref(true)
const error = ref('')
const renderError = ref('')
const pages = ref([])
const zoom = ref(1)
const manualZoom = ref(false)
const baseWidth = ref(595)
const fitScale = ref(1)

const effectiveScale = computed(() => fitScale.value * zoom.value)

/** 按 data-page 从 DOM 取 canvas，避免 v-for 函数 ref 在重渲染时丢引用 */
function canvasOf(num) {
  return scrollRef.value?.querySelector(`canvas[data-page="${num}"]`) || null
}

let pdfDoc = null
let observer = null
let renderSeq = 0
let loadSeq = 0
let resizeTimer = null

function computeFitScale() {
  const el = scrollRef.value
  if (!el || !baseWidth.value) return 1
  const avail = el.clientWidth - 48
  return Math.max(0.3, Math.min(3, avail / baseWidth.value))
}

async function renderVisible() {
  if (!pdfDoc) return
  const seq = ++renderSeq
  const scale = fitScale.value * zoom.value
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  const next = []
  for (let i = 1; i <= pdfDoc.numPages; i++) {
    const page = await pdfDoc.getPage(i)
    const vp = page.getViewport({ scale })
    next.push({ num: i, w: Math.floor(vp.width), h: Math.floor(vp.height) })
  }
  if (seq !== renderSeq) return
  pages.value = next
  await nextTick()
  for (const p of pages.value) {
    if (seq !== renderSeq) return
    const canvas = canvasOf(p.num)
    if (!canvas) continue
    const page = await pdfDoc.getPage(p.num)
    const vp = page.getViewport({ scale })
    canvas.width = Math.floor(vp.width * dpr)
    canvas.height = Math.floor(vp.height * dpr)
    canvas.style.width = `${Math.floor(vp.width)}px`
    canvas.style.height = `${Math.floor(vp.height)}px`
    const ctx = canvas.getContext('2d')
    try {
      const params = { canvasContext: ctx, viewport: vp }
      if (dpr !== 1) params.transform = [dpr, 0, 0, dpr, 0, 0]
      await page.render(params).promise
      canvas.dataset.rendered = '1'
    } catch (e) {
      if (seq !== renderSeq) return
      renderError.value = e?.message || String(e)
    }
  }
}

async function load() {
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  renderError.value = ''
  try {
    const lib = await ensureLib()
    if (seq !== loadSeq) return
    const doc = await lib.getDocument({ url: props.src, withCredentials: true }).promise
    if (seq !== loadSeq) {
      try { doc?.destroy() } catch (e) { /* 忽略并发加载销毁异常 */ }
      return
    }
    pdfDoc = doc
    const first = await pdfDoc.getPage(1)
    if (seq !== loadSeq) return
    baseWidth.value = first.getViewport({ scale: 1 }).width
    fitScale.value = computeFitScale()
    loading.value = false
    await nextTick()
    if (seq !== loadSeq) return
    await renderVisible()
  } catch (e) {
    if (seq !== loadSeq) return
    loading.value = false
    error.value = 'PDF 原件加载失败：' + (e?.message || '请稍后重试')
  }
}

function reload() {
  renderSeq++
  try { pdfDoc?.destroy() } catch (e) { /* 忽略卸载异常 */ }
  pdfDoc = null
  pages.value = []
  renderError.value = ''
  zoom.value = 1
  manualZoom.value = false
  load()
}

watch(() => props.src, (next, prev) => {
  if (next && next !== prev) reload()
})

function stepZoom(delta) {
  manualZoom.value = true
  zoom.value = Math.max(0.5, Math.min(3, +(zoom.value + delta).toFixed(2)))
  renderVisible()
}

function resetFit() {
  manualZoom.value = false
  zoom.value = 1
  fitScale.value = computeFitScale()
  renderVisible()
}

onMounted(() => {
  load()
  observer = new ResizeObserver(() => {
    clearTimeout(resizeTimer)
    resizeTimer = setTimeout(() => {
      const nextFit = computeFitScale()
      if (Math.abs(nextFit - fitScale.value) < 0.02) return
      fitScale.value = nextFit
      if (!manualZoom.value) renderVisible()
    }, 180)
  })
  if (scrollRef.value) observer.observe(scrollRef.value)
})

onBeforeUnmount(() => {
  observer?.disconnect()
  clearTimeout(resizeTimer)
  renderSeq++
  try { pdfDoc?.destroy() } catch (e) { /* 忽略卸载异常 */ }
})
</script>

<style scoped>
.pdfv { display: flex; flex-direction: column; min-height: 0; background: #F7F5F0; border: 1px solid #E8E4DB; border-radius: 10px; overflow: hidden; }
.pdfv-bar { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 7px 12px; background: #FFFDF9; border-bottom: 1px solid #EEE9DF; }
.pdfv-name { font-size: 11.5px; color: #8C8479; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.pdfv-tools { display: flex; align-items: center; gap: 6px; flex: none; }
.pdfv-zoom { display: inline-flex; align-items: center; gap: 2px; background: #F2EFE8; border-radius: 7px; padding: 1px; }
.pdfv-zoom button { width: 22px; height: 22px; border: 0; background: transparent; color: #6E6961; border-radius: 5px; cursor: pointer; font-size: 13px; line-height: 1; }
.pdfv-zoom button:hover:not(:disabled) { background: #fff; color: #8A4A20; }
.pdfv-zoom button:disabled { opacity: .35; cursor: default; }
.pdfv-zoom span { min-width: 40px; text-align: center; font-size: 11px; color: #6E6961; font-variant-numeric: tabular-nums; }
.pdfv-fit { display: inline-flex; align-items: center; height: 24px; border: 1px solid transparent; background: #F2EFE8; color: #6E6961; font-size: 11px; padding: 0 10px; border-radius: 6px; cursor: pointer; transition: all .15s; }
.pdfv-fit:hover { background: #EAE4D8; color: #3A3630; }
.pdfv-fit.on { background: #F6ECE4; border-color: #E7D5C1; color: #8A4A20; font-weight: 600; }
.pdfv-open {
  display: inline-flex; align-items: center; gap: 4px; height: 24px; padding: 0 10px;
  border-radius: 6px; border: 1px solid #E5D7C4; background: #FFFDF9;
  color: #8A4A20; font-size: 11px; font-weight: 500; text-decoration: none;
  white-space: nowrap; transition: all .15s;
}
.pdfv-open svg { width: 12px; height: 12px; transition: transform .15s; }
.pdfv-open:hover { background: #F6ECE4; border-color: #D4B593; color: #6E3814; box-shadow: 0 1px 2px rgba(138, 74, 32, .08); }
.pdfv-open:hover svg { transform: translate(1px, -1px); }
.pdfv-scroll { flex: 1; min-height: 0; overflow: auto; padding: 20px 24px 28px; display: flex; flex-direction: column; align-items: center; gap: 16px; }
.pdfv-scroll::-webkit-scrollbar { width: 8px; height: 8px; }
.pdfv-scroll::-webkit-scrollbar-thumb { background: #D9D0C2; border-radius: 999px; }
.pdfv-page { position: relative; background: #fff; box-shadow: 0 2px 10px rgba(27, 25, 22, .10); border-radius: 3px; overflow: hidden; flex: none; }
.pdfv-page canvas { display: block; }
.pdfv-num { position: absolute; right: 8px; bottom: 6px; font-size: 10px; color: #B3AA9C; background: rgba(255, 255, 255, .82); padding: 0 5px; border-radius: 4px; }
.pdfv-state { margin: 40px auto; font-size: 12.5px; color: #8C8479; }
.pdfv-state.err { color: #B0442E; }
</style>
