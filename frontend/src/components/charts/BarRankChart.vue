<template>
  <figure class="rank-chart">
    <div ref="el" class="chart-canvas" role="img" :aria-label="ariaLabel" :style="{ height: height + 'px' }"></div>
    <figcaption v-if="caption">{{ caption }}</figcaption>
  </figure>
</template>
<script setup>
import { computed } from 'vue'
import { useChart } from './useChart'

const props = defineProps({
  items: { type: Array, default: () => [] },
  caption: { type: String, default: '' },
  accentStrong: { type: String, default: '#2f6b47' },
  accentSoft: { type: String, default: '#8dba9a' }
})

const rows = computed(() => props.items || [])
const height = computed(() => Math.max(120, rows.value.length * 40 + 46))
const ariaLabel = computed(() => rows.value.length
  ? `正评率排名：${rows.value.map(r => `${r.name} ${(Number(r.rate) || 0).toFixed(1)}%`).join('，')}`
  : '暂无评价数据')

const el = useChart(() => {
  const ordered = rows.value.slice().reverse()
  return {
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: 'rgba(255,255,255,0.96)',
      borderColor: '#dfe8dd',
      textStyle: { color: '#40593b', fontSize: 12 },
      formatter: (params) => {
        const index = rows.value.length - 1 - params[0].dataIndex
        const row = rows.value[index]
        if (!row) return ''
        const base = `${row.name}：${(Number(row.rate) || 0).toFixed(1)}%`
        return row.total
          ? `${base}<br/>有用 ${row.positive} 条 / 没用 ${row.negative} 条（共 ${row.total} 条）`
          : `${base}<br/>暂无评价`
      }
    },
    grid: { left: 6, right: 62, top: 30, bottom: 4, containLabel: true },
    xAxis: {
      type: 'value', min: 0, max: 100,
      axisLine: { show: false }, axisTick: { show: false },
      axisLabel: { formatter: '{value}%', color: '#839184', fontSize: 11 },
      splitLine: { lineStyle: { color: '#e8eee5' } }
    },
    yAxis: {
      type: 'category',
      data: ordered.map(item => item.name),
      axisLine: { show: false }, axisTick: { show: false },
      axisLabel: { color: '#536b59', fontSize: 12.5 }
    },
    series: [{
      type: 'bar',
      barWidth: 20,
      data: ordered.map((item, i) => {
        const originalIndex = rows.value.length - 1 - i
        return {
          value: Math.min(100, Math.max(0, Number(item.rate) || 0)),
          itemStyle: {
            color: originalIndex === 0 && (Number(item.rate) || 0) > 0 ? props.accentStrong : props.accentSoft,
            borderRadius: [0, 3, 3, 0]
          }
        }
      }),
      label: {
        show: true, position: 'right',
        formatter: (p) => `${Number(p.value).toFixed(1)}%`,
        color: '#65796a', fontSize: 11.5
      }
    }]
  }
}, () => props.items)
</script>
<style scoped>
.rank-chart{margin:16px 24px 6px}
.rank-chart .chart-canvas{width:100%}
.rank-chart figcaption{margin:8px 0 0;color:#839184;font-size:12px;line-height:1.7}
@media(max-width:760px){.rank-chart{margin:12px 12px 4px}}
</style>
