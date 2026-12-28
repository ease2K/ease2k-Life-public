import assert from 'node:assert/strict'
import test from 'node:test'
import { findStock, stockAlerts, maxStock, restockTarget, stockText, stockUpdate } from '../apps/merchant-web/src/pages/catalog/stock.ts'

const original = { kind: 'dish', productId: 3, available: 10 }

test('首次调整按打开时的库存校验，不把商品名提交给接口', () => {
  assert.deepEqual(stockUpdate({ ...original, name: '米饭' }, original, 0, false),
    { kind: 'dish', productId: 3, expected: 10, available: 0 })
})

test('下单扣减后须核对新库存，保留目标份数并使用刷新值重试', () => {
  const latest = { ...original, productId: '3', available: 8 }
  assert.equal(stockUpdate(original, latest, 15, false), undefined)
  assert.deepEqual(stockUpdate(original, latest, 15, true),
    { kind: 'dish', productId: 3, expected: 8, available: 15 })
})

test('刷新中、商品消失或同编号套餐均不能代替原菜品提交', () => {
  for (const latest of [undefined, { ...original, productId: 4 }, { ...original, kind: 'setmeal' }]) {
    assert.equal(stockUpdate(original, latest, 5, true), undefined)
  }
})

test('不限量和售罄均为有效库存，核对文案与列表一致', () => {
  assert.deepEqual([-1, 0, 5].map(stockText), ['不限量', '售罄', '5 份'])
  for (const available of [-1, 0]) {
    assert.equal(stockUpdate(original, { ...original, available }, 6, true).expected, available)
  }
})

test('补货遇到并发扣减时保留增量，核对后按新余量提交', () => {
  const latest = { ...original, available: 7 }
  assert.equal(restockTarget(original, 5), 15)
  const target = restockTarget(latest, 5)
  assert.equal(target, 12)
  assert.equal(stockUpdate(original, latest, target, false), undefined)
  assert.deepEqual(stockUpdate(original, latest, target, true),
    { kind: 'dish', productId: 3, expected: 7, available: 12 })
})

test('售罄套餐可以补货，拒绝不限量、无效增量、加载中和超出上限', () => {
  const soldOut = { ...original, kind: 'setmeal', available: 0 }
  assert.equal(restockTarget(soldOut, maxStock), maxStock)
  for (const amount of [-1, 0, 0.5, NaN, Infinity, maxStock + 1]) {
    assert.equal(restockTarget(soldOut, amount), undefined)
  }
  assert.equal(restockTarget(original, maxStock), undefined)
  assert.equal(restockTarget(undefined, 3), undefined)
  assert.equal(restockTarget({ ...original, available: -1 }, 3), undefined)
})

// 模拟全店清单包含同号菜品、套餐、停售及不限量商品，售罄优先且不打乱原列表。
test('预警按在售余量升序排列，包含阈值边界，按类型独立筛选', () => {
  const dish = { ...original, status: 1, available: 5 }
  const meal = { ...dish, kind: 'setmeal', available: 0 }
  const items = [dish, { ...dish, productId: 4, available: -1 }, meal,
    { ...dish, status: 0, available: 0 }, { ...dish, status: undefined }, { ...dish, productId: 5, available: 6 }]
  assert.deepEqual(stockAlerts(items, 5), [meal, dish])
  assert.deepEqual(stockAlerts(items, 3), [meal])
  assert.deepEqual(stockAlerts(items, 5, 'dish'), [dish])
  assert.deepEqual(stockAlerts(items, 5, 'setmeal'), [meal])
  assert.equal(items[0], dish)
})

// 只用最新快照核对原商品。快捷补货保留原校验，成功刷新后解除预警。
test('同号套餐快捷补货不误改菜品，补货后重新计算预警', () => {
  const meal = { ...original, kind: 'setmeal', status: 1, available: 0, name: '午餐', quick: true }
  const latest = { ...meal, productId: '3', available: 2 }
  assert.equal(findStock([original], meal), undefined)
  assert.equal(findStock(undefined, meal), undefined)
  assert.equal(findStock([original, latest], meal), latest)
  const target = restockTarget(latest, 5)
  assert.equal(stockUpdate(meal, latest, target, false), undefined)
  assert.deepEqual(stockUpdate(meal, latest, target, true), { kind: 'setmeal', productId: 3, expected: 2, available: 7 })
  assert.deepEqual(stockAlerts([{ ...latest, available: target }], 5), [])
})
