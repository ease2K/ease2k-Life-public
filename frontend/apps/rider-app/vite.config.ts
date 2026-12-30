import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 骑手 H5 独立运行，沿用员工认证和本店的派单接口。
const server = {
  host: '127.0.0.1',
  port: 5177,
  strictPort: true,
  proxy: {
    '/api/': { target: 'http://127.0.0.1:8080', rewrite: (path: string) => path.replace(/^\/api\//, '/admin/') },
  },
}
export default defineConfig({
  root: 'src', base: './', plugins: [react()], server, preview: server,
  build: { outDir: '../dist/build/h5', emptyOutDir: true },
})
