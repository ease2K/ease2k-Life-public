import assert from 'node:assert/strict'
import test from 'node:test'
import { createElement as h } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createServer } from 'vite'
import axios from 'axios'

// 只在内存中渲染，预填查询状态并拦截请求，不连接本地业务服务。
test('到店券和外卖券独立展示，订单筛选与接口参数一致', async (t) => {
  const server = await createServer({
    root: import.meta.dirname,
    server: { middlewareMode: true, hmr: false, watch: null },
    optimizeDeps: { noDiscovery: true },
  })
  t.after(() => server.close())
  for (const name of ['sessionStorage', 'localStorage']) {
    const original = Object.getOwnPropertyDescriptor(globalThis, name)
    t.after(() => original ? Object.defineProperty(globalThis, name, original) : delete globalThis[name])
    Object.defineProperty(globalThis, name, { configurable: true, value: { getItem: key => key === 'token' ? 'test-session' : null } })
  }
  const { ShopDetail } = await server.ssrLoadModule('/src/pages/shop/ShopDetailPage.tsx')
  const { DeliveryCoupons } = await server.ssrLoadModule('/src/components/shop/DeliveryCoupons.tsx')
  const { MyOrders } = await server.ssrLoadModule('/src/pages/user/VoucherOrders.tsx')
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, retryOnMount: false } } })
  const render = (component, url = '/') => renderToStaticMarkup(
    h(QueryClientProvider, { client }, h(MemoryRouter, { initialEntries: [url] },
      h(Routes, null, h(Route, { path: '/:id?', element: h(component) })))))
  const failed = queryKey => client.prefetchQuery({ queryKey, queryFn: () => Promise.reject(Error('断网')) })

  client.setQueryData(['shop', 25], { id: 25, name: '早餐店', images: '' })
  client.setQueryData(['delivery-coupons', 25, true], [{ id: 1, title: '满减外卖券', state: 'NEW' }])
  await failed(['offers', 25])
  const html = render(ShopDetail, '/25')
  assert.match(html, /到店券加载失败/)
  assert.match(html, /满减外卖券/)
  assert.doesNotMatch(html, /外卖券加载失败/)

  client.setQueryData(['offers', 25], [{ id: 2, title: '早餐到店券', payValue: 500, actualValue: 800 }])
  await failed(['delivery-coupons', 25, true])
  const deliveryError = render(ShopDetail, '/25')
  assert.match(deliveryError, /外卖券加载失败/)
  assert.match(deliveryError, /早餐到店券/)
  assert.doesNotMatch(deliveryError, /到店券加载失败/)

  const mine = ['delivery-coupons', undefined, true]
  await failed(mine)
  assert.match(render(DeliveryCoupons), /外卖券加载失败/)
  client.setQueryData(mine, [])
  assert.match(render(DeliveryCoupons), /暂无外卖券/)

  const calls = []
  const adapter = axios.defaults.adapter
  t.after(() => { axios.defaults.adapter = adapter })
  axios.defaults.adapter = async ({ url, params }) => {
    calls.push([url, params])
    return { data: { success: true, data: [] } }
  }
  for (const [queryKey, path] of [
    [['offers', 25], '/voucher/list/25'],
    [['delivery-coupons', 25, true], '/voucher/delivery/shop/25'],
    [mine, '/voucher/delivery/mine'],
  ]) {
    await client.refetchQueries({ queryKey })
    assert.deepEqual(calls.pop(), [path, undefined])
  }
  for (const state of [0, 1, 2, 3, -1]) {
    const queryKey = ['voucher-orders', state, 2]
    await failed(queryKey)
    assert.match(render(MyOrders, '/?state=' + state + '&page=2'), /到店券订单加载失败/)
    await client.refetchQueries({ queryKey })
    assert.deepEqual(calls.pop(), ['/voucher-order/mine', { current: 2, state }])
  }
})
