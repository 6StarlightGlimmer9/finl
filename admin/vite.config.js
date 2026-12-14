import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.dirname(fileURLToPath(import.meta.url))
const backendPort = Number(process.env.VITE_BACKEND_PORT || 8081)

export default defineConfig({
  plugins: [vue()],
  // 复用主前端的 public 目录（封面 /covers/* 等静态资源），dev 与构建产物都能直接访问
  publicDir: path.resolve(root, '../frontend/public'),
  server: {
    port: Number(process.env.VITE_PORT || 5175),
    strictPort: true,
    fs: {
      // 允许 import 主前端的共享样式文件（../frontend/src/*.css）
      allow: [root, path.resolve(root, '../frontend/src')]
    },
    proxy: { '/api': { target: `http://localhost:${backendPort}`, changeOrigin: true } }
  }
})
