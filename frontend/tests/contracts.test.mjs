import assert from 'node:assert/strict'
import test from 'node:test'
import { couponPaths } from '@life/shared-api'
import { orderStatus } from '@life/shared-types'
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
