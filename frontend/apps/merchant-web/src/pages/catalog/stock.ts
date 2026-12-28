import type { Id } from '../../types/merchant'

export type Stock = { kind: 'dish' | 'setmeal'; productId: Id; available: number; name?: string; status?: number }

export function stockText(value: number) {
  return value < 0 ? '不限量' : value === 0 ? '售罄' : value + ' 份'
}

// 刷新后只允许按已核对的库存提交。再次发生并发变化时，仍由服务端校验 expected。
export function stockUpdate(original: Stock, latest: Stock | undefined, available: number, confirmed: boolean) {
  if (!latest || original.kind !== latest.kind || String(original.productId) !== String(latest.productId)) return
  if (original.available !== latest.available && !confirmed) return
  return { kind: original.kind, productId: original.productId, expected: latest.available, available }
}

export const maxStock = 2147483647

// 补货只适用于有限库存。冲突后按重新读取的余量计算，预览和提交共用同一个目标。
export function restockTarget(latest: Stock | undefined, quantity: number) {
  if (!latest || latest.available < 0 || !Number.isInteger(quantity) || quantity <= 0) return
  const target = latest.available + quantity
  if (target <= maxStock) return target
}

// 只提示在售且有限量的商品。统计使用全店库存，不能受菜单分页或搜索条件影响。
export function stockAlerts(items: Stock[], threshold: number, kind?: Stock['kind']) {
  return items.filter(item => (!kind || kind === item.kind) && item.status === 1
    && item.available >= 0 && item.available <= threshold)
    .sort((a, b) => a.available - b.available)
}

// 库存接口可能将编号序列化为字符串，菜品和套餐同号时仍须分开核对。
export function findStock(items: Stock[] | undefined, original: Stock) {
  return items?.find(item => item.kind === original.kind && String(item.productId) === String(original.productId))
}
