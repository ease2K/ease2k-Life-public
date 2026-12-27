import './api/platform'
import './api/customer'
import '@life/shared-theme'
import './styles/customer.css'
import { lazy, Suspense, useLayoutEffect, useSyncExternalStore } from 'react'
import { createRoot } from 'react-dom/client'
import { PageQuery, PageActive, pages, subscribe } from './navigation'
import MenuPage from './pages/index'

const routes = new Map([
  ['/pages/address/index', lazy(() => import('./pages/address'))],
  ['/pages/changes/index', lazy(() => import('./pages/changes'))],
  ['/pages/checkout/index', lazy(() => import('./pages/checkout'))],
  ['/pages/orders/index', lazy(() => import('./pages/orders'))],
  ['/pages/orders/detail', lazy(() => import('./pages/orders/detail'))],
])

function App() {
  const stack = useSyncExternalStore(subscribe, pages)
  const current = stack[stack.length - 1]
  useLayoutEffect(() => {
    document.title = current.path === '/pages/changes/index' ? '更新日志' : 'ease2k-Takeout · 顾客点餐'
    window.scrollTo(0, current.scroll)
  }, [current])

  return stack.map((page) => {
    const Page = routes.get(page.path) ?? MenuPage
    const active = page === current
    return (
      <PageActive.Provider key={page.id} value={active}>
        <div hidden={!active}>
          <Suspense fallback={<div className="life-loading" role="status">正在加载页面…</div>}>
            <PageQuery.Provider value={page.query}><Page /></PageQuery.Provider>
          </Suspense>
        </div>
      </PageActive.Provider>
    )
  })
}

createRoot(document.getElementById('app')!).render(<App />)
