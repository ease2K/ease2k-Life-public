import test from 'node:test'
import assert from 'node:assert/strict'
import { orderLink, orderSource } from '../apps/merchant-web/src/pages/order/order-links.ts'

const pages = [{ path: '/reviews', label: '订单评价' }, { path: '/inform', label: '通知中心' }]

test('跨页查单保留长编号，来源由登录后可见导航解析', () => {
  const link = orderLink('9007199254740993', '/reviews')
  const params = new URLSearchParams(link.split('?')[1])
  assert.equal(params.get('orderId'), '9007199254740993')
  assert.equal(orderSource(params, pages), pages[0])
  assert.equal(orderSource(new URLSearchParams(orderLink('1&from=/refunds', '/inform').split('?')[1]), pages), pages[1])
})

test('普通查单、不可见退款页面、外部地址及非来源导航均不显示返回入口', () => {
  for (const query of ['orderId=1', 'from=/reviews', 'orderId=1&from=/refunds',
    'orderId=1&from=https://example.org', 'orderId=1&from=/account']) {
    assert.equal(orderSource(new URLSearchParams(query), [...pages, { path: '/account', label: '账号' }]), undefined)
  }
})
