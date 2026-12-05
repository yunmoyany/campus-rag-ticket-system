<template>
  <div class="wx-docs">
    <div class="wx-phead">
      <h2>检索评估</h2>
      <span class="cnt">Top-K 命中诊断</span>
    </div>

    <div class="wx-evalgrid">
      <div class="wx-card2">
        <div class="hd">
          <span class="t">检索测试</span>
          <span class="m">不改库，只观察检索</span>
        </div>
        <textarea v-model="question" class="wx-ta" placeholder="输入一个学生的真实提问，例如：图书馆周末开放到几点？"></textarea>
        <div class="row">
          <label>策略</label>
          <div class="wx-seg">
            <span v-for="s in strategies" :key="s" :class="{ on: strategy === s }" @click="strategy = s">{{ s }}</span>
          </div>
        </div>
        <div class="row">
          <label>返回条数 Top-K</label>
          <div class="wx-seg">
            <span v-for="k in [1, 3, 5, 10]" :key="k" :class="{ on: topK === k }" @click="topK = k">{{ k }}</span>
          </div>
          <div class="wx-eval-btns">
            <button class="wx-btn" :disabled="running || comparing" @click="runCompare">
              {{ comparing ? '对比中…' : '四路对比' }}
            </button>
            <button class="wx-btn p" :disabled="running || comparing" @click="run">
              {{ running ? '检索中…' : '运行检索' }}
            </button>
          </div>
        </div>
        <div class="tips">
          VECTOR 走向量语义，KEYWORD 走字面匹配，HYBRID 融合两者，BM25_RRF 用倒数排名融合。点「四路对比」可同屏横向比较 4 种策略的召回结果与耗时。
        </div>
      </div>

      <div class="wx-card2">
        <div class="hd">
          <span class="t">评测记录</span>
          <span class="m">{{ stats.total || 0 }} 条样本</span>
        </div>
        <div v-if="!stats.strategies?.length" class="wx-tempty" style="padding: 28px 0">
          还没有评测记录。评测需要一组「问题 + 正确片段」的标注用例，跑一次后会在这里累积。
        </div>
        <div v-else class="wx-evaltable">
          <div class="wx-tr th eval">
            <span>策略</span><span>样本</span><span>Top1</span><span>Top3</span><span>MRR</span><span>时延</span>
          </div>
          <div v-for="s in stats.strategies" :key="s.strategy" class="wx-tr eval">
            <span class="strong">{{ s.strategy }}</span>
            <span class="num">{{ s.sampleCnt }}</span>
            <span class="num">{{ pct(s.top1Rate) }}</span>
            <span class="num">{{ pct(s.top3Rate) }}</span>
            <span class="num">{{ (s.mrr ?? 0).toFixed(2) }}</span>
            <span class="num">{{ Math.round(s.avgLatency || 0) }}ms</span>
          </div>
        </div>
        <div class="tips">
          Top1 / Top3 指正确片段是否落在前 1 / 前 3 条；MRR 越接近 1 说明正确答案排得越靠前。
        </div>
      </div>
    </div>

    <div v-if="compareGroups.length" class="wx-results">
      <div class="wx-sec">同题四路对比 · Top-{{ topK }} · 总耗时 {{ latency }}ms</div>
      <div class="wx-cmp-grid">
        <div v-for="g in compareGroups" :key="g.strategy" class="wx-cmp-col">
          <div class="wx-cmp-hd">
            <b>{{ g.strategy }}</b>
            <span>{{ g.results.length }} 条 · {{ g.latencyMs }}ms</span>
          </div>
          <div v-if="!g.results.length" class="wx-cmp-empty">未命中片段</div>
          <div v-for="(r, ri) in g.results" :key="r.chunkId" class="wx-cmp-item">
            <div class="wx-cmp-top">
              <span class="wx-cmp-no">#{{ ri + 1 }}</span>
              <span class="wx-cmp-doc" :title="r.docName">{{ r.docName }}</span>
              <span class="wx-cmp-sc">{{ r.score.toFixed(3) }}</span>
            </div>
            <p class="wx-cmp-txt">{{ r.content }}</p>
          </div>
        </div>
      </div>
    </div>

    <div v-else-if="results.length" class="wx-results">
      <div class="wx-sec">命中片段 · {{ results.length }} 条 · 耗时 {{ latency }}ms</div>
      <div v-for="(r, i) in results" :key="r.chunkId" class="wx-hitrow">
        <div class="no">{{ i + 1 }}</div>
        <div class="body">
          <div class="top">
            <span class="doc">{{ r.docName }}</span>
            <span class="score">{{ r.score.toFixed(3) }}</span>
            <span class="bar"><i :style="{ width: Math.min(100, r.score * 100) + '%' }"></i></span>
          </div>
          <p>{{ r.content }}</p>
        </div>
      </div>
    </div>

    <div v-else-if="ran && !running && !comparing" class="wx-tempty" style="padding: 40px 0">
      这次没有命中任何片段。可能是知识库里确实没有相关内容，也可能需要调整策略或提高 Top-K。
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { searchKnowledge, compareSearch, evaluationStats } from '../../api/knowledge'

const strategies = ['HYBRID', 'VECTOR', 'KEYWORD', 'BM25_RRF']
const question = ref('图书馆周末开放到几点？')
const strategy = ref('HYBRID')
const topK = ref(3)
const results = ref([])
const compareGroups = ref([])
const running = ref(false)
const comparing = ref(false)
const ran = ref(false)
const latency = ref(0)
const stats = ref({ total: 0, strategies: [] })

const pct = v => (v == null ? '—' : (v * 100).toFixed(0) + '%')

async function run() {
  const q = question.value.trim()
  if (!q) { ElMessage.warning('请输入一个提问'); return }
  running.value = true
  ran.value = true
  compareGroups.value = []
  const t0 = performance.now()
  try {
    const data = await searchKnowledge({ question: q, strategy: strategy.value, topK: topK.value })
    results.value = data.results || []
    latency.value = Math.round(performance.now() - t0)
  } catch (e) {
    results.value = []
    ElMessage.error(e.message)
  } finally {
    running.value = false
  }
}

async function runCompare() {
  const q = question.value.trim()
  if (!q) { ElMessage.warning('请输入一个提问'); return }
  comparing.value = true
  ran.value = true
  results.value = []
  const t0 = performance.now()
  try {
    const data = await compareSearch({ question: q, topK: topK.value })
    compareGroups.value = data.strategies || []
    latency.value = Math.round(performance.now() - t0)
  } catch (e) {
    compareGroups.value = []
    ElMessage.error(e.message)
  } finally {
    comparing.value = false
  }
}

async function loadStats() {
  try {
    stats.value = await evaluationStats()
  } catch { /* 无评测记录时接口可能为空，忽略 */ }
}

onMounted(loadStats)
</script>

<style scoped>
.wx-eval-btns{margin-left:auto;display:flex;align-items:center;gap:8px}
.wx-cmp-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}
.wx-cmp-col{background:#fff;border:1px solid #EAE6DF;border-radius:10px;padding:10px;display:flex;flex-direction:column;gap:8px;min-width:0}
.wx-cmp-hd{display:flex;align-items:center;justify-content:space-between;padding-bottom:6px;border-bottom:1px solid #F0ECE4;font-size:12px}
.wx-cmp-hd b{color:#8A4A20;font-weight:600}
.wx-cmp-hd span{font-size:11px;color:#9A948A}
.wx-cmp-empty{font-size:11.5px;color:#9A948A;text-align:center;padding:18px 0}
.wx-cmp-item{padding:8px;border-radius:7px;background:#FCFBF8;border:1px solid #F0ECE4;display:flex;flex-direction:column;gap:4px}
.wx-cmp-top{display:flex;align-items:center;gap:5px;min-width:0}
.wx-cmp-no{font-size:10.5px;font-weight:600;color:#8A4A20;background:#F6ECE4;padding:1px 5px;border-radius:4px;flex-shrink:0}
.wx-cmp-doc{font-size:11.5px;color:#2F2B26;font-weight:500;flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.wx-cmp-sc{font-size:10.5px;color:#6E6961;font-variant-numeric:tabular-nums;flex-shrink:0}
.wx-cmp-txt{margin:0;font-size:11px;line-height:1.6;color:#5F5A52;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
@media(max-width:1180px){.wx-cmp-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:720px){.wx-cmp-grid{grid-template-columns:1fr}}
</style>
