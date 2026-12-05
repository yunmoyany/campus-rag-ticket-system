<template>
  <div class="wx-stats">
    <div v-if="admin.statsError" class="wx-stats-tip">
      {{ admin.statsError }} · 当前展示的是示例数据
    </div>

    <div class="wx-kpis">
      <div class="kpi">
        <div class="lb">累计回答</div>
        <div class="nm">{{ k.answers }}<small>次</small></div>
        <div class="df">近 {{ days }} 天 · 日均 <b>{{ k.daily }}</b> 次</div>
      </div>
      <div class="kpi kpi-link" title="点击前往工单工作台" @click="admin.view = 'board'">
        <div class="lb">转人工工单<span class="kpi-go">↗</span></div>
        <div class="nm">{{ k.tickets }}<small>单</small></div>
        <div class="df">转人工率 <b>{{ k.rate }}%</b> · 待处理 {{ k.pending }}</div>
      </div>
      <div class="kpi">
        <div class="lb">已解决</div>
        <div class="nm">{{ k.done }}<small>单</small></div>
        <div class="df">解决率 <b>{{ k.solveRate }}%</b> · 平均 {{ k.avgHours }} 小时</div>
      </div>
      <div class="kpi kpi-link" title="点击前往资料管理" @click="admin.view = 'docs'">
        <div class="lb">已入库资料<span class="kpi-go">↗</span></div>
        <div class="nm">{{ k.docs }}<small>份</small></div>
        <div class="df">支撑 {{ k.answers }} 次问答检索</div>
      </div>
    </div>

    <div class="wx-charts">
      <div class="card full">
        <div class="ch">
          <span class="t">近 {{ days }} 日咨询量</span>
          <div class="ch-right">
            <div class="ch-days">
              <button type="button" :class="{ on: days === 7 }" @click="switchDays(7)">7 天</button>
              <button type="button" :class="{ on: days === 30 }" @click="switchDays(30)">30 天</button>
            </div>
            <span class="m">次 / 日</span>
          </div>
        </div>
        <div class="note">实线为问答量，虚线为转人工量，悬停可看当日明细</div>
        <div ref="trendEl" class="wx-echart wide"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">热门检索词</span><span class="m">次</span></div>
        <div class="note">检索命中词，反映学生真正关心的问题</div>
        <div ref="termEl" class="wx-echart"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">工单状态分布</span><span class="m">{{ k.tickets }} 单</span></div>
        <div class="note">待处理 {{ k.pending }} 单 · 已闭环 {{ k.done }} 单</div>
        <div ref="statusEl" class="wx-echart"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">工单处理时长</span><span class="m">平均 {{ k.avgHours }}h</span></div>
        <div class="note">从创建到解决的耗时分布，样本 {{ k.sampleCount }} 单</div>
        <div ref="durEl" class="wx-echart"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">问题分类占比</span><span class="m">{{ k.answers }} 次</span></div>
        <div class="note">按提问内容自动归类，用于发现知识库缺口</div>
        <div ref="catEl" class="wx-echart"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">工单评价</span><span class="m">平均 {{ rating.average }} 分</span></div>
        <div class="note">已解决 {{ rating.solved }} 单中 {{ rating.rated }} 单被评价，五星为满分</div>
        <div ref="rateEl" class="wx-echart"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">检索置信度分布</span><span class="m">阈值 {{ threshold.toFixed(2) }}</span></div>
        <div class="note">低于阈值的提问会转人工，而不是硬答</div>
        <div ref="scoreEl" class="wx-echart"></div>
      </div>

      <div class="card wide">
        <div class="ch"><span class="t">主题对比雷达</span><span class="m">满意度 / 提问热度</span></div>
        <div class="note">实线是正面评价占比，虚线是该主题的提问量（按最大值归一），两条线距离越大说明「问得多但答得不好」</div>
        <div ref="radarEl" class="wx-echart wide"></div>
      </div>

      <div class="card">
        <div class="ch"><span class="t">响应时延分布</span><span class="m">P90 {{ latency.p90 }}ms</span></div>
        <div class="note">中位 {{ latency.p50 }}ms · 平均 {{ latency.average }}ms · 样本 {{ latency.sampleCount }} 次</div>
        <div ref="latEl" class="wx-echart"></div>
      </div>

      <div class="card full">
        <div class="ch">
          <span class="t">知识盲区 · 待补清单</span>
          <span class="m">{{ blindSpots.length }} 个高频未覆盖问题</span>
        </div>
        <div class="note">聚合自转人工工单（AI_FALLBACK）与低于置信度阈值的提问，方便定位待补充的校园资料</div>
        <div v-if="!blindSpots.length" class="wx-tempty" style="padding: 20px 0">
          暂无未覆盖盲区，当前知识库覆盖情况良好
        </div>
        <div v-else class="wx-blind-list">
          <div v-for="(b, idx) in blindSpots" :key="b.question" class="wx-blind-row">
            <span class="wx-blind-no">{{ idx + 1 }}</span>
            <span class="wx-blind-q" :title="b.question">{{ b.question }}</span>
            <span class="wx-blind-src">{{ b.source }}</span>
            <span v-if="b.pendingCount > 0" class="wx-blind-badge warn">待处理 {{ b.pendingCount }}</span>
            <span class="wx-blind-cnt">{{ b.count }} 次</span>
            <span v-if="b.lastTime" class="wx-blind-dt">{{ b.lastTime }}</span>
            <button type="button" class="wx-blind-go" @click="admin.view = 'docs'">去补资料 →</button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import { admin, loadStats } from '../../composables/useAdmin'
import { useChart } from '../charts/useChart'

const days = ref(7)
function switchDays(d) {
  if (days.value === d) return
  days.value = d
  loadStats(d)
}
const ACC = '#B4652F'
const INK = '#6E6961'
const MUTE = '#9C958B'
const LINE = '#F0EDE6'

const s = computed(() => admin.stats)

const k = computed(() => {
  const st = s.value
  if (!st?.totals) {
    return {
      answers: 115, tickets: 21, done: 17, docs: 4, pending: 4,
      daily: '16.4', rate: '18.3', solveRate: '81.0', avgHours: '4.2', sampleCount: 12
    }
  }
  const t = st.totals
  const closed = (st.status || []).filter(x => x.name === 'RESOLVED' || x.name === 'CLOSED').reduce((a, b) => a + b.count, 0)
  return {
    answers: t.questions, tickets: t.tickets, done: closed, docs: t.documents,
    pending: t.pending,
    daily: (t.questions / days.value).toFixed(1),
    rate: t.questions ? ((t.tickets / t.questions) * 100).toFixed(1) : '0.0',
    solveRate: t.tickets ? ((closed / t.tickets) * 100).toFixed(1) : '0.0',
    avgHours: (st.resolutionTime?.averageHours ?? 0).toFixed(1),
    sampleCount: st.resolutionTime?.sampleCount ?? 0
  }
})

const FALLBACK_TREND = [8, 12, 19, 15, 22, 26, 13].map((q, i) => ({
  date: '2026-11-' + (13 + i),
  questions: q,
  tickets: [1, 2, 3, 1, 4, 3, 2][i]
}))
const trend = computed(() => {
  const list = s.value?.trend
  return (list && list.length) ? list : FALLBACK_TREND
})
const trendDays = computed(() => trend.value.map(d => String(d.date || '').slice(5)))

const FALLBACK_TERMS = [
  { name: '图书馆', count: 18 }, { name: '宿舍电费', count: 14 }, { name: '缓考', count: 11 },
  { name: '校园卡', count: 8 }, { name: '奖学金', count: 6 }
]
const hotTerms = computed(() => {
  const list = s.value?.hotTerms
  const arr = (list && list.length) ? list.slice(0, 5) : FALLBACK_TERMS
  return [...arr].sort((a, b) => a.count - b.count)
})

const STATUS_META = {
  PENDING: { label: '待处理', color: '#C0553D' },
  PROCESSING: { label: '处理中', color: '#C2913A' },
  RESOLVED: { label: '已解决', color: '#5C8B5A' },
  CLOSED: { label: '已关闭', color: '#B4B2A9' }
}
const statusList = computed(() => {
  const list = s.value?.status
  if (!list || !list.length) {
    return [
      { name: '待处理', value: 3, color: '#C0553D' },
      { name: '处理中', value: 1, color: '#C2913A' },
      { name: '已解决', value: 9, color: '#5C8B5A' },
      { name: '已关闭', value: 2, color: '#B4B2A9' }
    ]
  }
  return list.map(x => ({
    name: STATUS_META[x.name]?.label || x.name,
    value: x.count,
    color: STATUS_META[x.name]?.color || '#B4B2A9'
  }))
})

const duration = computed(() => {
  const list = s.value?.resolutionTime?.distribution
  if (list && list.length) return list
  return [
    { name: '不足1小时', count: 3 }, { name: '1至3小时', count: 2 }, { name: '3至8小时', count: 2 },
    { name: '8至24小时', count: 1 }, { name: '24小时以上', count: 1 }
  ]
})

const categories = computed(() => {
  const list = s.value?.categories
  const arr = (list && list.length) ? list.slice(0, 5) : [
    { name: '图书馆', count: 26 }, { name: '教务', count: 21 }, { name: '后勤', count: 18 }, { name: '其他', count: 13 }
  ]
  return [...arr].sort((a, b) => a.count - b.count)
})

const topics = computed(() => {
  const list = s.value?.insights?.topics
  if (!list || !list.length) {
    return [
      { name: '图书馆', rate: 92, total: 13 }, { name: '教务', rate: 85, total: 11 },
      { name: '后勤', rate: 78, total: 9 }, { name: '校园卡', rate: 88, total: 8 }, { name: '学生资助', rate: 64, total: 6 }
    ]
  }
  // 按样本量从多到少排列，让人先看到可信的数据
  return [...list].sort((a, b) => b.total - a.total).slice(0, 5)
    .map(t => ({ name: t.name, rate: t.total ? Math.round(t.rate) : 0, total: t.total }))
})

const scoreBuckets = computed(() => {
  const list = s.value?.scoreBuckets
  if (list && list.length) return list
  return [
    { name: '0.0-0.2', count: 0 }, { name: '0.2-0.4', count: 17 }, { name: '0.4-0.6', count: 26 },
    { name: '0.6-0.8', count: 26 }, { name: '0.8-1.0', count: 9 }
  ]
})
const threshold = computed(() => Number(s.value?.threshold ?? 0.55))
const thresholdIdx = computed(() => Math.min(4, Math.max(0, Math.floor(threshold.value / 0.2))))
const lowScore = computed(() =>
  scoreBuckets.value.slice(0, 2).reduce((a, b) => a + b.count, 0)
)

const latency = computed(() => s.value?.latency || {
  sampleCount: 78, average: 980, p50: 969, p90: 1295,
  buckets: [
    { name: '< 800ms', count: 22 }, { name: '800-1500ms', count: 56 },
    { name: '1500-2500ms', count: 0 }, { name: '≥ 2500ms', count: 0 }
  ]
})

const blindSpots = computed(() => s.value?.blindSpots || [])

const axisBase = {
  axisLine: { lineStyle: { color: '#E8E4DB' } },
  axisTick: { show: false },
  axisLabel: { fontSize: 10, color: MUTE }
}
const tooltipBase = {
  backgroundColor: '#fff',
  borderColor: '#E8E4DB',
  borderWidth: 1,
  textStyle: { color: '#2A2722', fontSize: 11 },
  extraCssText: 'box-shadow:0 6px 18px rgba(30,22,14,.10);border-radius:8px;padding:8px 10px;'
}

const trendEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis' },
  legend: { right: 0, top: 0, icon: 'roundRect', itemWidth: 9, itemHeight: 9, itemGap: 12, textStyle: { fontSize: 10, color: INK } },
  grid: { left: 34, right: 22, top: 32, bottom: 20 },
  xAxis: { type: 'category', data: trendDays.value, boundaryGap: false, ...axisBase },
  yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: LINE } }, axisLabel: { fontSize: 10, color: MUTE } },
  series: [
    {
      name: '问答量', type: 'line', smooth: true, data: trend.value.map(d => d.questions || 0),
      symbol: 'circle', symbolSize: 5, itemStyle: { color: ACC },
      lineStyle: { width: 2, color: ACC }, areaStyle: { color: 'rgba(180,101,47,0.07)' }
    },
    {
      name: '转人工', type: 'line', smooth: true, data: trend.value.map(d => d.tickets || 0),
      symbol: 'circle', symbolSize: 4, itemStyle: { color: '#B4AFA4' },
      lineStyle: { width: 1.5, type: 'dashed', color: '#B4AFA4' }
    }
  ]
}), s)

const termEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' } },
  grid: { left: 62, right: 30, top: 6, bottom: 4 },
  xAxis: { type: 'value', show: false },
  yAxis: {
    type: 'category', data: hotTerms.value.map(w => w.name),
    axisLine: { show: false }, axisTick: { show: false },
    axisLabel: { fontSize: 10.5, color: INK }
  },
  series: [{
    type: 'bar', data: hotTerms.value.map(w => w.count), barWidth: 9,
    itemStyle: { color: ACC, borderRadius: [0, 4, 4, 0] },
    label: { show: true, position: 'right', fontSize: 10, color: MUTE }
  }]
}), s)

const statusEl = useChart(() => ({
  title: {
    text: String(k.value.tickets),
    subtext: '总工单',
    left: 'center',
    top: '34%',
    itemGap: 2,
    textStyle: { fontSize: 18, fontWeight: 600, color: '#2F2B26' },
    subtextStyle: { fontSize: 10.5, color: MUTE }
  },
  tooltip: { ...tooltipBase, trigger: 'item', formatter: '{b}：{c} 单（{d}%）' },
  legend: {
    bottom: 0, left: 'center', icon: 'circle', itemWidth: 7, itemHeight: 7,
    itemGap: 12, textStyle: { fontSize: 10, color: INK }
  },
  series: [{
    type: 'pie', radius: ['52%', '74%'], center: ['50%', '43%'],
    itemStyle: { borderColor: '#fff', borderWidth: 2 },
    label: { show: false }, labelLine: { show: false },
    emphasis: { scale: true, scaleSize: 4 },
    data: statusList.value.map(x => ({ name: x.name, value: x.value, itemStyle: { color: x.color } }))
  }]
}), s)

const DUR_SHORT = { '不足1小时': '< 1h', '1至3小时': '1–3h', '3至8小时': '3–8h', '8至24小时': '8–24h', '24小时及以上': '≥ 24h' }
const durEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: '{b}<br/>工单数：{c}' },
  grid: { left: 8, right: 10, top: 18, bottom: 26 },
  xAxis: {
    type: 'category', data: duration.value.map(d => d.name),
    ...axisBase, axisLabel: { fontSize: 10, color: MUTE, interval: 0, formatter: v => DUR_SHORT[v] || v }
  },
  yAxis: { type: 'value', minInterval: 1, show: false },
  series: [{
    type: 'bar', data: duration.value.map(d => d.count), barWidth: '52%',
    itemStyle: { color: ACC, borderRadius: [4, 4, 0, 0], opacity: .88 },
    label: { show: true, position: 'top', fontSize: 10, color: INK }
  }]
}), s)

const catEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' } },
  grid: { left: 62, right: 30, top: 6, bottom: 4 },
  xAxis: { type: 'value', show: false },
  yAxis: {
    type: 'category', data: categories.value.map(c => c.name),
    axisLine: { show: false }, axisTick: { show: false },
    axisLabel: { fontSize: 10.5, color: INK }
  },
  series: [{
    type: 'bar', data: categories.value.map(c => c.count), barWidth: 9,
    itemStyle: { color: '#C08A5E', borderRadius: [0, 4, 4, 0] },
    label: { show: true, position: 'right', fontSize: 10, color: MUTE }
  }]
}), s)

const scoreEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: '{b}<br/>回答数：{c}' },
  grid: { left: 30, right: 12, top: 24, bottom: 26 },
  xAxis: {
    type: 'category', data: scoreBuckets.value.map(x => x.name),
    ...axisBase, axisLabel: { fontSize: 9.5, color: MUTE, interval: 0 }
  },
  yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: LINE } }, axisLabel: { fontSize: 10, color: MUTE } },
  series: [{
    type: 'bar', data: scoreBuckets.value.map(x => x.count), barWidth: '54%',
    itemStyle: { color: ACC, borderRadius: [4, 4, 0, 0], opacity: .85 },
    label: { show: true, position: 'top', fontSize: 10, color: INK },
    markLine: {
      silent: true, symbol: 'none',
      lineStyle: { color: '#C0553D', width: 1.4, type: 'dashed' },
      label: { formatter: '阈值 ' + threshold.value.toFixed(2), fontSize: 9.5, color: '#C0553D', position: 'end', backgroundColor: '#fff', padding: [2, 4], borderRadius: 3 },
      data: [{ xAxis: thresholdIdx.value }]
    }
  }]
}), s)

const latEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: '{b}<br/>回答数：{c}' },
  grid: { left: 30, right: 12, top: 24, bottom: 26 },
  xAxis: {
    type: 'category', data: latency.value.buckets.map(x => x.name),
    ...axisBase, axisLabel: { fontSize: 9.5, color: MUTE, interval: 0 }
  },
  yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: LINE } }, axisLabel: { fontSize: 10, color: MUTE } },
  series: [{
    type: 'bar', data: latency.value.buckets.map(x => x.count), barWidth: '46%',
    itemStyle: { color: '#C08A5E', borderRadius: [4, 4, 0, 0], opacity: .9 },
    label: { show: true, position: 'top', fontSize: 10, color: INK }
  }]
}), s)

const rating = computed(() => s.value?.rating || {
  average: 0, rated: 0, solved: 0,
  buckets: [1, 2, 3, 4, 5].map(i => ({ star: i, count: 0 }))
})

const radarData = computed(() => {
  const list = topics.value
  const maxTotal = Math.max(1, ...list.map(t => t.total || 0))
  return {
    indicator: list.map(t => ({ name: t.name, max: 100 })),
    sat: list.map(t => t.rate),
    heat: list.map(t => Math.round(((t.total || 0) / maxTotal) * 100))
  }
})

const radarEl = useChart(() => ({
  tooltip: { ...tooltipBase, trigger: 'item' },
  legend: { bottom: 0, left: 'center', icon: 'roundRect', itemWidth: 9, itemHeight: 9, itemGap: 14, textStyle: { fontSize: 10, color: INK } },
  radar: {
    center: ['50%', '46%'], radius: '58%',
    indicator: radarData.value.indicator,
    axisName: { fontSize: 10, color: INK },
    splitLine: { lineStyle: { color: LINE } },
    splitArea: { areaStyle: { color: ['#FCFBF7', '#FFFFFF'] } },
    axisLine: { lineStyle: { color: LINE } }
  },
  series: [{
    type: 'radar', symbolSize: 4,
    data: [
      {
        value: radarData.value.sat, name: '正面评价占比',
        itemStyle: { color: ACC }, lineStyle: { width: 1.8, color: ACC },
        areaStyle: { color: 'rgba(180,101,47,0.13)' }
      },
      {
        value: radarData.value.heat, name: '提问热度',
        itemStyle: { color: '#B4AFA4' },
        lineStyle: { width: 1.4, color: '#B4AFA4', type: 'dashed' }
      }
    ]
  }]
}), s)

const rateEl = useChart(() => ({
  tooltip: {
    ...tooltipBase, trigger: 'axis', axisPointer: { type: 'shadow' },
    formatter: p => `${p[0].name} 星：${p[0].value} 单`
  },
  grid: { left: 30, right: 16, top: 20, bottom: 24 },
  xAxis: {
    type: 'category',
    data: [...rating.value.buckets].reverse().map(b => b.star + ' 星'),
    ...axisBase, axisLabel: { fontSize: 10, color: MUTE, interval: 0 }
  },
  yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: LINE } }, axisLabel: { fontSize: 10, color: MUTE } },
  series: [{
    type: 'bar', barWidth: '48%',
    data: [...rating.value.buckets].reverse().map(b => ({
      value: b.count,
      itemStyle: {
        color: b.count === 0 ? '#D8D3C7' : b.star >= 4 ? '#5C8B5A' : b.star === 3 ? '#C2913A' : '#C0553D',
        borderRadius: [4, 4, 0, 0]
      }
    })),
    label: { show: true, position: 'top', fontSize: 10, color: INK }
  }]
}), s)
</script>

<style scoped>
.kpi-link{cursor:pointer;transition:border-color .15s,transform .15s,box-shadow .15s}
.kpi-link:hover{border-color:#D8B89C;transform:translateY(-1px);box-shadow:0 4px 14px rgba(138,74,32,.07)}
.kpi-link .lb{display:flex;align-items:center;justify-content:space-between}
.kpi-go{font-size:11px;color:#B4652F;opacity:.65;transition:opacity .15s,transform .15s}
.kpi-link:hover .kpi-go{opacity:1;transform:translate(1px,-1px)}
.ch-right{display:flex;align-items:center;gap:10px}
.ch-days{display:inline-flex;background:#F3EFE6;padding:2px;border-radius:7px;gap:2px}
.ch-days button{border:0;background:transparent;padding:2px 8px;font-size:11px;color:#6E6961;border-radius:5px;cursor:pointer;line-height:1.5}
.ch-days button.on{background:#fff;color:#8A4A20;font-weight:600;box-shadow:0 1px 2px rgba(0,0,0,.06)}
.wx-blind-list{display:flex;flex-direction:column;gap:6px;margin-top:6px}
.wx-blind-row{display:flex;align-items:center;gap:10px;padding:8px 10px;border:1px solid #EFECE4;border-radius:8px;background:#FCFBF8;font-size:12px}
.wx-blind-no{width:20px;height:20px;border-radius:6px;background:#F4EDE4;color:#8A4A20;font-size:11px;font-weight:600;display:inline-flex;align-items:center;justify-content:center;flex-shrink:0}
.wx-blind-q{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:#2F2B26;font-weight:500}
.wx-blind-src{font-size:11px;color:#8A8275;background:#F3EFE6;padding:2px 7px;border-radius:999px;flex-shrink:0}
.wx-blind-badge.warn{font-size:11px;color:#A85828;background:#F6ECE4;padding:2px 7px;border-radius:999px;flex-shrink:0;font-weight:500}
.wx-blind-cnt{font-size:11.5px;color:#575148;font-variant-numeric:tabular-nums;flex-shrink:0}
.wx-blind-dt{font-size:11px;color:#9A948A;flex-shrink:0}
.wx-blind-go{border:0;background:transparent;color:#8A4A20;font-size:11.5px;font-weight:500;cursor:pointer;flex-shrink:0;padding:2px 6px;border-radius:5px}
.wx-blind-go:hover{background:#F6ECE4}
</style>
