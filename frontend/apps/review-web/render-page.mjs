import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { createElement as h } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createServer } from 'vite'

// 内存路由模拟页面重新挂载，不连接真实账号或业务服务。
export async function renderPage(t) {
  // 收藏和到店券测试并行冷启动时，避免 Vite 同时将依赖缓存重命名到同一目录。
  const cacheDir = await mkdtemp(join(tmpdir(), 'life-review-vite-'))
  let server
  t.after(async () => {
    try {
      await server?.close()
    } finally {
      await rm(cacheDir, { recursive: true, force: true })
    }
  })
  server = await createServer({
    cacheDir,
    root: import.meta.dirname,
    server: { middlewareMode: true, hmr: false, ws: false, watch: null },
    optimizeDeps: { noDiscovery: true },
  })
  for (const name of ['sessionStorage', 'localStorage']) {
    const original = Object.getOwnPropertyDescriptor(globalThis, name)
    t.after(() => original ? Object.defineProperty(globalThis, name, original) : delete globalThis[name])
    Object.defineProperty(globalThis, name, { configurable: true, value: { getItem: key => key === 'token' ? 'test-session' : null } })
  }
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, retryOnMount: false } } })
  const render = (component, url = '/') => renderToStaticMarkup(
    h(QueryClientProvider, { client }, h(MemoryRouter, { initialEntries: [url] },
      h(Routes, null, h(Route, { path: '/:id?', element: h(component) })))))
  return { server, client, render }
}
