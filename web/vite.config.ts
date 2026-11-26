import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    // 开发时把 /api 转发到 Spring Boot，避免跨域；生产环境由 Nginx 做同样的事
    proxy: { '/api': 'http://127.0.0.1:8080' },
  },
})
