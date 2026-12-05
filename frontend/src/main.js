import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import AppIcon from './components/AppIcon.vue'
import BrandMark from './components/BrandMark.vue'

const app = createApp(App)
app.component('AppIcon', AppIcon)
app.component('BrandMark', BrandMark)
app.use(ElementPlus)
app.use(router)
app.mount('#app')
import './style.css'
