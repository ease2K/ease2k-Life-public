import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 保持原 H5 静态目录和同源接口，开发环境仍从根路径打开。
export default defineConfig(({ command }) => ({
  root: 'src',
  base: command === 'build' ? '/h5/' : '/',
  plugins: [react()],
  build: { outDir: '../dist/build/h5', emptyOutDir: true },
  server: {
    host: '127.0.0.1',
    port: 5174,
    strictPort: true,
    proxy: {
      '/user/': {
        target: 'http://127.0.0.1:8080',
        // 仅本机 HTTP 开发时允许访客 Cookie 回传。
        configure(proxy) {
          proxy.on('proxyRes', (response, request) => {
            if (request.socket.remoteAddress !== '127.0.0.1') return
            const cookies = response.headers['set-cookie']
            if (cookies)
              response.headers['set-cookie'] = cookies.map((cookie) =>
                cookie.startsWith('ease2k_h5_guest=') ? cookie.replace(/;\s*Secure(?=;|$)/i, '') : cookie,
              )
          })
        },
      },
    },
  },
}))
