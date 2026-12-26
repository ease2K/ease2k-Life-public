import assert from 'node:assert/strict'
import test from 'node:test'
import { percent, summarize, period, rangeError, trendPath } from '../apps/merchant-web/src/utils/performance-data.ts'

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

test('按北京时间跨年并含首尾两日，闰年 366 天可查', () => {
  const midnight = new Date('2025-12-31T16:00:00Z')
  assert.deepEqual(period(7, midnight), { begin: '2025-12-26', end: '2026-01-01' })
  assert.equal(rangeError(period(1, midnight)), '')
  assert.equal(rangeError({ begin: '2024-01-01', end: '2024-12-31' }), '')
  assert.match(rangeError({ begin: '2024-01-01', end: '2025-01-01' }), /366/)
  assert.match(rangeError({ begin: '2025-01-01', end: '2024-01-01' }), /早于/)
})

test('趋势图单日居中，零值贴底，缺失值断线', () => {
  assert.equal(trendPath([0], 1, 1), 'M50 100')
  assert.equal(trendPath([2, 1, NaN, 0, 2], 5, 2), 'M0 0 L25 50  M75 100 L100 0')
})
