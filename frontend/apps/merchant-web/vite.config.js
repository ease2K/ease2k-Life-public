import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  resolve: { dedupe: ["react", "react-dom"] },
  server: {
    host: '127.0.0.1',
    port: 5175,
    strictPort: true,
    proxy: {
      // 独立商家使用自己的会话，不能走外卖员工接口的路径改写。
      '/merchant-api/': { target: 'http://127.0.0.1:8080' },
      '/imgs/': { target: 'http://127.0.0.1:5173' },
      '/api/': {
        target: 'http://127.0.0.1:8080',
        rewrite: (path) => path.replace(/^\/api\//, '/admin/'),
      },
      '/ws/': {
        target: 'http://127.0.0.1:8080',
        ws: true,
      },
    },
  },
})
