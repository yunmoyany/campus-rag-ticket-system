import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import echarts from './echarts'

/**
 * 把一个 ECharts 实例绑到模板里的 div 上。
 * @param {() => object} buildOption 返回 ECharts option 的函数
 * @param {any} source 响应式数据源，变化时重新 setOption
 * @returns {import('vue').Ref<HTMLElement|null>} 挂到模板 ref 上
 */
export function useChart(buildOption, source) {
  const el = ref(null)
  let chart = null
  let observer = null

  const apply = () => {
    if (!chart) return
    chart.setOption(buildOption(), true)
  }

  onMounted(() => {
    if (!el.value) return
    chart = echarts.init(el.value, null, { renderer: 'canvas' })
    apply()
    if (typeof ResizeObserver !== 'undefined') {
      observer = new ResizeObserver(() => { if (chart) chart.resize() })
      observer.observe(el.value)
    }
  })

  onBeforeUnmount(() => {
    if (observer) { observer.disconnect(); observer = null }
    if (chart) { chart.dispose(); chart = null }
  })

  watch(source, apply, { deep: true })

  return el
}
