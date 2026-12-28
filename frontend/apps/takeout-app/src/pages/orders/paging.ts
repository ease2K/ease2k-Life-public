// 订单按时间倒序分页。翻页期间新增订单可能让相邻两页交叠，保留位置并更新状态。
export function mergeOrderPage<T extends { id: number }>(
  previous: T[], records: T[], total: number, page: number, pageSize: number,
) {
  const unique = new Map(previous.map(order => [order.id, order]))
  for (const order of records) unique.set(order.id, order)
  const orders = [...unique.values()]
  // 页码已到末尾但笔数对不上，或追加没有进展时，继续翻页无法找回前面的订单。
  const exhausted = page * pageSize >= total || !records.length || orders.length === previous.length
  const state = orders.length === total ? 'done'
    : exhausted || orders.length > total ? 'changed' : 'more'
  return { orders, state } as const
}
