<template>
  <div class="distribution-chart">
    <div ref="el" class="chart-canvas" :style="{ height: height + 'px' }"></div>
  </div>
</template>
<script setup>
import { computed } from 'vue'
import { useChart } from './useChart'

const props = defineProps({
  items: { type: Array, default: () => [] },
  // 百分比分母；传 0 表示按最大值归一化（用于「热点关键词」这类只比大小的场景）
  total: { type: Number, default: 0 },
  // (item, percent) => 右侧标签文案；不传则显示 count
  labelFormat: { type: Function, default: null },
  // 是否显示底部百分比刻度
  showAxis: { type: Boolean, default: true },
  color: { type: String, default: '#6f9d79' },
  unit: { type: String, default: '' },
  // 用哪个字段做类目名（工单状态传 label 以显示中文）
  nameKey: { type: String, default: 'name' }
})

const rows = computed(() => (props.items || []).filter(item => item && item[props.nameKey]))
const height = computed(() => Math.max(84, rows.value.length * 38 + 24))

function percentOf(item) {
  const count = Number(item.count) || 0
  if (props.total > 0) return Math.min(100, count / props.total * 100)
  const peak = Math.max(1, ...rows.value.map(r => Number(r.count) || 0))
  return count / peak * 100
}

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
        const item = rows.value[index]
        if (!item) return ''
        return props.total > 0
          ? `${item[props.nameKey]}：${item.count}${props.unit}（${Math.round(percentOf(item))}%）`
          : `${item[props.nameKey]}：${item.count}${props.unit}`
      }
    },
    grid: { left: 4, right: 72, top: 6, bottom: props.showAxis ? 2 : 4, containLabel: true },
    xAxis: {
      type: 'value', min: 0, max: 100,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { show: props.showAxis, formatter: '{value}%', color: '#839184', fontSize: 11 },
      splitLine: { show: props.showAxis, lineStyle: { color: '#f1f4f0' } }
    },
    yAxis: {
      type: 'category',
      data: ordered.map(item => item[props.nameKey]),
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: '#536b59', fontSize: 12 }
    },
    series: [{
      type: 'bar',
      barWidth: 12,
      data: ordered.map(item => ({
        value: Number(percentOf(item).toFixed(2)),
        itemStyle: { color: item.color || props.color, borderRadius: 6 }
      })),
      label: {
        show: true,
        position: 'right',
        color: '#65796a',
        fontSize: 11.5,
        formatter: (p) => {
          const index = rows.value.length - 1 - p.dataIndex
          const item = rows.value[index]
          if (!item) return ''
          return props.labelFormat
            ? props.labelFormat(item, Math.round(percentOf(item)))
            : `${item.count}${props.unit}`
        }
      }
    }]
  }
}, () => props.items)
</script>
<style scoped>
.distribution-chart{margin:12px 20px 2px}
.distribution-chart .chart-canvas{width:100%}
@media(max-width:760px){.distribution-chart{margin:8px 8px 2px}}
</style>
