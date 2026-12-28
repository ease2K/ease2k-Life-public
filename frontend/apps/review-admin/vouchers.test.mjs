import test from 'node:test'
import assert from 'node:assert/strict'
import { campaignPath, cents, draft, phase, tradeId, tradePath } from './src/voucher-data.ts'

test('到店券按分计算金额，关键词不能覆盖券种或页码', () => {
  assert.equal(cents('0.29'), 29)
  assert.equal(cents('8.8'), 880)
  for (const bad of ['-1', '1e2', '3.001', '', '900719925474099.99']) assert.throws(() => cents(bad))
  assert.equal(campaignPath(1, ' A&B ', 3), '/platform/review-vouchers?type=1&keyword=A%26B&page=3')
})

test('普通券不带秒杀字段，秒杀按北京时间校验区间和库存', () => {
  const data = new FormData()
  for (const [k, v] of Object.entries({ shop: '1', title: ' 午餐 ', rules: '限堂食', price: '0', face: '10',
    stock: '12', begin: '2037-01-01T10:00', end: '2037-01-01T11:00' })) data.set(k, v)
  assert.deepEqual(draft(data, 0), { shopId: 1, title: '午餐', subTitle: '', rules: '限堂食', type: 0,
    payValue: 0, actualValue: 1000, validDays: 30 })
  data.set('validDays', '0')
  assert.throws(() => draft(data, 0))
  data.set('validDays', '7')
  assert.equal(draft(data, 1).validDays, 7)
  assert.equal(draft(data, 1).beginTime, '2037-01-01 10:00')
  data.set('stock', '0')
  assert.throws(() => draft(data, 1))
  data.set('stock', '5')
  data.set('end', data.get('begin'))
  assert.throws(() => draft(data, 1))
  data.set('price', '10.01')
  assert.throws(() => draft(data, 0))
})

test('秒杀开始时可抢、结束时不可抢，跨时区判断一致', () => {
  const row = { status: 1, beginTime: '2037-01-01 10:00:00', endTime: '2037-01-01 11:00:00', stock: 1 }
  const start = Date.parse('2037-01-01T02:00:00Z')
  assert.equal(phase(row, start - 1), '未开始')
  assert.equal(phase(row, start), '进行中')
  assert.equal(phase({ ...row, stock: 0 }, start), '已售罄')
  assert.equal(phase(row, start + 3600000), '已结束')
})

test('平台查流水保留长订单号，拒绝路径片段、科学计数法及超出 Long 的值', () => {
  assert.equal(tradeId(' # 9007199254740993 '), '9007199254740993')
  assert.equal(tradeId('9223372036854775807'), '9223372036854775807')
  for (const text of ['', '#', '0', '-1', '2e5', '12/logs', '3?state=1', '9223372036854775808']) {
    assert.equal(tradeId(text), undefined)
  }
})

test('平台交易筛选随分页发送，退款、核销、补偿保持独立口径', () => {
  const root = '/platform/voucher-orders'
  assert.equal(tradePath(1, 1, 0), root + '?page=1')
  assert.equal(tradePath(1, 2, 5), root + '?page=2&state=5')
  assert.equal(tradePath(2, 1, 5), root + '/refunds?page=1')
  assert.equal(tradePath(3, 1, 5), root + '?page=1&state=3')
  assert.equal(tradePath(4, 1, 5), root + '/compensations?page=1')
})
