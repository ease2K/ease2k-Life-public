import type { ReorderLine } from '../../api/customer'

// 小计只包含本次可追加的商品，原购物袋、优惠及配送费留到结算核对。
export function reorderSummary(lines: ReorderLine[]) {
  let quantity = 0
  let subtotal = 0
  let skipped = 0
  for (const line of lines) {
    if (line.reason || line.price == null) {
      skipped++
      continue
    }
    quantity += line.quantity
    subtotal += line.quantity * line.price
  }
  return { quantity, subtotal, skipped }
}
