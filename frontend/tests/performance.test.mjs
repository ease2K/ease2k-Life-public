import assert from 'node:assert/strict'
import test from 'node:test'
import { percent, summarize } from '../apps/merchant-web/src/utils/performance-data.ts'

test('两店订单量不同，平台按总单量计算完成率并按分汇总营业额', () => {
  const totals = summarize([
    { orders: 1, completed: 1, turnover: 0.1 },
    { orders: 9, completed: 2, turnover: 0.2 },
  ])
  assert.deepEqual(totals, { orders: 10, completed: 3, turnover: 0.3 })
  assert.equal(percent(totals.completed, totals.orders), '30.0%')
  assert.equal(percent(0.1, totals.turnover), '33.3%')
})

test('区分无订单和有订单但尚未完成', () => {
  assert.deepEqual(summarize([]), { orders: 0, completed: 0, turnover: 0 })
  assert.equal(percent(0, 0), '—')
  assert.equal(percent(0, 2), '0.0%')
})
