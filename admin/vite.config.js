import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 生产 base 必须是 /mk/admin/（nginx alias 目录）；dev 里用 5173 直接访问
export default defineConfig({
  base: '/mk/admin/',
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      // dev 直连本地起的后端（冒烟脚本同款：18082）；生产走 nginx /mk/api
      '/mk/api': {
        target: 'http://127.0.0.1:18082',
        changeOrigin: true,
        rewrite: p => p.replace(/^\/mk/, '')
      }
    }
  },
  build: {
    outDir: 'dist',
    chunkSizeWarningLimit: 1500
  }
})
