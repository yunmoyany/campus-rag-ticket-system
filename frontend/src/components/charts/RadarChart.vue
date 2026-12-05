<template>
  <figure class="radar-chart">
    <div ref="el" class="chart-canvas" role="img" :aria-label="ariaLabel"></div>
    <figcaption v-if="caption">{{ caption }}</figcaption>
  </figure>
</template>
<script setup>
import { computed } from 'vue'
import { useChart } from './useChart'

const props = defineProps({
  items: { type: Array, default: () => [] },
  caption: { type: String, default: '' }
})

const rows = computed(() => (props.items || []).filter(item => item && item.name))
const ariaLabel = computed(() => rows.value.length
  ? `六维雷达图：${rows.value.map(l => `${l.name} ${(Number(l.value) || 0).toFixed(1)}%`).join('，')}`
  : '暂无维度数据')

const el = useChart(() => ({
  tooltip: {
    trigger: 'item',
    backgroundColor: 'rgba(255,255,255,0.96)',
    borderColor: '#dfe8dd',
    textStyle: { color: '#40593b', fontSize: 12 },
    formatter: () => rows.value.map(l => `${l.name}：${(Number(l.value) || 0).toFixed(1)}%`).join('<br/>')
  },
  radar: {
    center: ['50%', '53%'],
    radius: '62%',
    shape: 'polygon',
    indicator: rows.value.map(item => ({ name: item.name, max: 100 })),
    axisName: { color: '#536b59', fontSize: 12 },
    splitNumber: 4,
    splitLine: { lineStyle: { color: '#e6ece4' } },
    splitArea: { areaStyle: { color: ['rgba(255,255,255,0)', 'rgba(240,245,236,0.45)'] } },
    axisLine: { lineStyle: { color: '#e6ece4' } }
  },
  series: [{
    type: 'radar',
    symbolSize: 7,
    data: [{
      name: '服务效能',
      value: rows.value.map(item => Math.min(100, Math.max(0, Number(item.value) || 0))),
      areaStyle: { color: 'rgba(61,116,82,0.16)' },
      lineStyle: { color: '#3d7452', width: 2 },
      itemStyle: { color: '#3d7452' }
    }]
  }]
}), () => props.items)
</script>
<style scoped>
.radar-chart{margin:6px 18px 4px}
.radar-chart .chart-canvas{width:100%;height:326px}
.radar-chart figcaption{margin:6px 0 0;color:#839184;font-size:12px;line-height:1.7}
@media(max-width:760px){.radar-chart{margin:4px 8px 2px}.radar-chart .chart-canvas{height:280px}}
</style>
