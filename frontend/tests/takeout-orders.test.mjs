import assert from 'node:assert/strict'
import test from 'node:test'
import { mergeOrderPage } from '../apps/takeout-app/src/pages/orders/paging.ts'
import { reorderSummary } from '../apps/takeout-app/src/pages/orders/reorder.ts'

const first = [{ id: 4 }, { id: 3 }]

// 插入新订单造成跨页交叠，已有订单使用后一次的状态并保持原位。
test('相邻页重复时更新订单并保留后续翻页入口，末页缺记录时提示刷新', () => {
  const next = mergeOrderPage(first, [{ id: 3, status: 5 }, { id: 2 }], 5, 2, 2)
  assert.deepEqual(next.orders, [{ id: 4 }, { id: 3, status: 5 }, { id: 2 }])
  assert.equal(next.state, 'more')
  assert.equal(mergeOrderPage(next.orders, [{ id: 1 }], 5, 3, 2).state, 'changed')
  assert.deepEqual(first, [{ id: 4 }, { id: 3 }])
})

// 接口返回空页或重复页时停止无效追加，普通末页和空列表正常结束。
test('区分无进展、总数缩小和正常结束', () => {
  for (const records of [[], first]) {
    assert.equal(mergeOrderPage(first, records, 8, 2, 2).state, 'changed')
  }
  assert.equal(mergeOrderPage(first, [], 1, 2, 2).state, 'changed')
  assert.equal(mergeOrderPage(first, [{ id: 2 }], 3, 2, 2).state, 'done')
  assert.equal(mergeOrderPage([], [], 0, 1, 2).state, 'done')
})

// 原购物袋和库存不足的明细不计入本次追加金额，零元商品仍可加入。
test('复购只累计可加入的份数和当前单价', () => {
  const item = { id: 1, name: '面', previous: 1200, price: 1350, quantity: 2, existing: 3 }
  assert.deepEqual(reorderSummary([
    item, { ...item, id: 2, reason: '库存不足' }, { ...item, id: 3, price: 0 },
  ]), { quantity: 4, subtotal: 2700, skipped: 1 })
  assert.deepEqual(reorderSummary([{ ...item, price: null }]), { quantity: 0, subtotal: 0, skipped: 1 })
  assert.deepEqual(reorderSummary([]), { quantity: 0, subtotal: 0, skipped: 0 })
})
