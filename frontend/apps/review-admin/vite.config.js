import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 复用平台接口，独立端口隔离商家后台和平台管理后台的浏览器存储。
const proxy = {
  '/api/': {
    target: 'http://127.0.0.1:8080',
    rewrite: path => path.replace(/^\/api\//, '/admin/'),
  },
}
const server = { host: '127.0.0.1', port: 5176, strictPort: true, proxy }
// 将图形渲染层单独缓存，控制台业务代码更新时可复用。
export default defineConfig({
  plugins: [react()], server, preview: server,
  build: { rolldownOptions: { output: { codeSplitting: { groups: [
    { name: 'renderer', test: /node_modules\/zrender\// },
  ] } } } },
})
