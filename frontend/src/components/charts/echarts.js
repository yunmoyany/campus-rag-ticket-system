// ECharts 按需注册：只打进实际用到的图表与组件，避免全量包体
import * as echarts from 'echarts/core'
import { BarChart, LineChart, RadarChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, RadarComponent, TooltipComponent, MarkLineComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([
  BarChart, LineChart, RadarChart, PieChart,
  GridComponent, LegendComponent, RadarComponent, TooltipComponent, MarkLineComponent,
  CanvasRenderer
])

export default echarts
