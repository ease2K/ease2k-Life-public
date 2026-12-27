import type { Id } from '../../types/merchant'

export type Stock = { kind: 'dish' | 'setmeal'; productId: Id; available: number }

export function stockText(value: number) {
  return value < 0 ? '不限量' : value === 0 ? '售罄' : value + ' 份'
}

// 刷新后只允许按已核对的库存提交。再次发生并发变化时，仍由服务端校验 expected。
export function stockUpdate(original: Stock, latest: Stock | undefined, available: number, confirmed: boolean) {
  if (!latest || original.kind !== latest.kind || String(original.productId) !== String(latest.productId)) return
  if (original.available !== latest.available && !confirmed) return
  return { kind: original.kind, productId: original.productId, expected: latest.available, available }
}
