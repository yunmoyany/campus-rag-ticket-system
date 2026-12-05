<template>
  <div class="stacked-chart">
    <div ref="el" class="chart-canvas" :style="{ height: height + 'px' }"></div>
    <p v-if="!rows.length" class="empty">暂无回答评价数据</p>
  </div>
</template>
<script setup>
import { computed } from 'vue'
import { useChart } from './useChart'

const props = defineProps({ items: { type: Array, default: () => [] } })

const rows = computed(() => (props.items || []).filter(item => (item.positive || 0) + (item.negative || 0) > 0))
const height = computed(() => Math.max(96, rows.value.length * 42 + 54))

const el = useChart(() => {
  // ECharts 类目轴第一个元素在最下方，反转让第一行显示在顶部
  const ordered = rows.value.slice().reverse()
  return {
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: 'rgba(255,255,255,0.96)',
      borderColor: '#dfe8dd',
      textStyle: { color: '#40593b', fontSize: 12 }
    },
    legend: {
      top: 0, right: 0, icon: 'roundRect', itemWidth: 10, itemHeight: 10, itemGap: 18,
      textStyle: { color: '#65796a', fontSize: 12 }
    },
    grid: { left: 6, right: 12, top: 36, bottom: 4, containLabel: true },
    xAxis: {
      type: 'value', minInterval: 1,
      axisLine: { show: false }, axisTick: { show: false },
      axisLabel: { color: '#839184', fontSize: 11 },
      splitLine: { lineStyle: { color: '#f1f4f0' } }
    },
    yAxis: {
      type: 'category',
      data: ordered.map(item => item.name),
      axisLine: { show: false }, axisTick: { show: false },
      axisLabel: { color: '#536b59', fontSize: 12 }
    },
    series: [
      {
        name: '有用', type: 'bar', stack: 'vote', barWidth: 16,
        data: ordered.map(item => item.positive || 0),
        itemStyle: { color: '#437fab', borderRadius: [3, 0, 0, 3] }
      },
      {
        name: '没用', type: 'bar', stack: 'vote', barWidth: 16,
        data: ordered.map(item => item.negative || 0),
        itemStyle: { color: '#e08a3c', borderRadius: [0, 3, 3, 0] }
      }
    ]
  }
}, () => props.items)
</script>
<style scoped>
.stacked-chart{margin:10px 24px 8px}
.stacked-chart .chart-canvas{width:100%}
.stacked-chart .empty{color:#839184;font-size:13px;text-align:center;padding:36px 0 24px}
@media(max-width:760px){.stacked-chart{margin:8px 12px 6px}}
</style>
