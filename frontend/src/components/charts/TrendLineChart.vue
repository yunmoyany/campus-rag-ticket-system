<template>
  <div class="trend-chart">
    <div ref="el" class="chart-canvas" role="img" :aria-label="ariaLabel"></div>
  </div>
</template>
<script setup>
import { computed } from 'vue'
import { useChart } from './useChart'

const props = defineProps({
  items: { type: Array, default: () => [] },
  label: { type: String, default: '提问' }
})

const rows = computed(() => props.items || [])
const ariaLabel = computed(() => rows.value.length
  ? `提问趋势：${rows.value.map(r => `${r.date} ${r.questions} 条`).join('，')}`
  : '暂无趋势数据')

const el = useChart(() => ({
  tooltip: {
    trigger: 'axis',
    backgroundColor: 'rgba(255,255,255,0.96)',
    borderColor: '#dfe8dd',
    textStyle: { color: '#40593b', fontSize: 12 },
    formatter: (params) => {
      const p = params[0]
      return `${p.axisValue}<br/>${props.label} ${p.value} 条`
    }
  },
  grid: { left: 4, right: 18, top: 20, bottom: 2, containLabel: true },
  xAxis: {
    type: 'category',
    boundaryGap: false,
    data: rows.value.map(r => r.date),
    axisLine: { lineStyle: { color: '#e8eee5' } },
    axisTick: { show: false },
    axisLabel: {
      color: '#738376',
      fontSize: 11,
      hideOverlap: true,
      formatter: (value) => (typeof value === 'string' && value.length >= 10 ? value.slice(5) : value)
    }
  },
  yAxis: {
    type: 'value', minInterval: 1,
    axisLine: { show: false }, axisTick: { show: false },
    axisLabel: { color: '#718274', fontSize: 11 },
    splitLine: { lineStyle: { color: '#e8eee5' } }
  },
  series: [{
    type: 'line',
    data: rows.value.map(r => r.questions || 0),
    symbol: 'circle', symbolSize: 7,
    lineStyle: { color: '#4f8661', width: 3 },
    itemStyle: { color: '#4f8661' },
    areaStyle: { color: 'rgba(79,134,97,0.08)' },
    emphasis: { scale: 1.4 }
  }]
}), () => props.items)
</script>
<style scoped>
.trend-chart .chart-canvas{width:100%;height:236px}
</style>
