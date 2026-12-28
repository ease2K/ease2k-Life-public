import { createElement as h } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createServer } from 'vite'

// 内存路由模拟页面重新挂载，不连接真实账号或业务服务。
export async function renderPage(t) {
  const server = await createServer({
    root: import.meta.dirname,
    server: { middlewareMode: true, hmr: false, ws: false, watch: null },
    optimizeDeps: { noDiscovery: true },
  })
  t.after(() => server.close())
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
