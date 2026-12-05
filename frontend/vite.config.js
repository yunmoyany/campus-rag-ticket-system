import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      // 把 /api 代理到后端，避免跨域
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
        // 注意：SSE 不要设置 ws，EventSource 走普通 HTTP 即可
      }
    }
  }
})
