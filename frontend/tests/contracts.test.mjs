import assert from 'node:assert/strict'
import test from 'node:test'
import { couponPaths } from '@life/shared-api'
import { customerOrderLabels, merchantOrderLabels, orderEventLabels, orderStatus } from '@life/shared-types'
import { returnToLife } from '../apps/takeout-app/src/api/platform.ts'
import { menuState, searchMenu } from '../apps/takeout-app/src/components/menu-state.ts'
import { yuanFromFen } from '@life/shared-utils'

test('券包、店铺和结算请求保持各自的路径与身份入口', () => {
  assert.equal(couponPaths.offers(), '/voucher/delivery/mine')
  assert.equal(couponPaths.offers(25), '/voucher/delivery/shop/25')
  assert.equal(couponPaths.claim(7), '/voucher/delivery/claim/7')
  assert.equal(couponPaths.available, '/user/order/coupons')
})

test('按分展示优惠，已接单和待派送共用状态 3', () => {
  assert.equal(yuanFromFen(0), 0)
  assert.equal(yuanFromFen(1), 0.01)
  assert.equal(yuanFromFen(1250).toFixed(2), '12.50')
  assert.deepEqual(orderStatus, {
    unpaid: 1, pending: 2, accepted: 3, delivering: 4, completed: 5, cancelled: 6,
  })
})

test('顾客和店员共用订单状态，接单后分别提示已接单与待派送', () => {
  assert.deepEqual(Object.keys(customerOrderLabels), Object.values(orderStatus).map(String))
  assert.equal(customerOrderLabels[orderStatus.accepted], '已接单')
  assert.deepEqual(merchantOrderLabels, { ...customerOrderLabels, [orderStatus.accepted]: '待派送' })
  assert.equal(orderEventLabels.ORDER_REJECTED, '商家拒单')
  assert.equal(orderEventLabels.ORDER_CANCELLED, '订单取消')
})

test('营业状态查询失败和打烊分别提供重试与查单入口，不能展示上次的菜单', () => {
  assert.equal(menuState(null, true, false, 2), 'checking')
  assert.equal(menuState(null, false, false, 2), 'unavailable')
  assert.equal(menuState(false, false, false, 2), 'closed')
})

test('仅营业且菜单读取成功后才展示空分类或菜品', () => {
  assert.equal(menuState(true, true, false, 0), 'loading')
  assert.equal(menuState(true, false, true, 0), 'failed')
  assert.equal(menuState(true, false, false, 0), 'empty')
  assert.equal(menuState(true, false, false, 2), 'ready')
})

test('返回 Life 仅导航至同源首页，本地开发保留主机名并切回点评端口', () => {
  for (const [origin, expected] of [
    ['https://life.example.test', 'https://life.example.test/'],
    ['http://localhost:5174', 'http://localhost:5173/'],
    ['http://127.0.0.1:5174', 'http://127.0.0.1:5173/'],
  ]) {
    const targets = []
    returnToLife({ origin, assign: url => targets.push(url) })
    assert.deepEqual(targets, [expected])
  }
})

test('搜索可跨名称和描述匹配，分类仍生效，清空不改变原菜单', () => {
  const items = [{ name: 'A 套餐', description: '鸡肉', categoryId: 1 }, { name: '鸡肉卷', categoryId: 2 }]
  assert.deepEqual(searchMenu(items, null, ' 鸡肉  a '), [items[0]])
  assert.deepEqual(searchMenu(items, 2, '鸡肉'), [items[1]])
  assert.deepEqual(searchMenu(items, 1, '卷'), [])
  assert.deepEqual(searchMenu(items, null, '  '), items)
})
