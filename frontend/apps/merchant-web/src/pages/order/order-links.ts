import type { Id } from '../../types/merchant'

const sources = ['/reviews', '/refunds', '/inform'] as const

export function orderLink(id: Id, source: typeof sources[number]) {
  return '#/order?' + new URLSearchParams({ orderId: String(id), from: source })
}

// 返回目标仅接受已知的订单来源，权限仍由当前登录账号的可见导航决定。
export function orderSource(params: URLSearchParams, pages: { path: string; label: string }[]) {
  if (!params.get('orderId')) return
  const source = sources.find(path => path === params.get('from'))
  if (source) return pages.find(page => page.path === source)
}
