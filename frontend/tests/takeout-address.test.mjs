import assert from 'node:assert/strict'
import test from 'node:test'
import { resolveAddress } from '../apps/takeout-app/src/pages/checkout/address.ts'

const home = { id: 1, isDefault: 1 }
const office = { id: 2, isDefault: 0 }

// 初次进入结算允许默认地址和唯一地址；多个非默认地址需要明确选择。
test('首次结算保留原有地址选择规则', () => {
  assert.equal(resolveAddress([office, home], null), home)
  assert.equal(resolveAddress([office], null), office)
  assert.equal(resolveAddress([office, { id: 3, isDefault: 0 }], null), undefined)
  assert.equal(resolveAddress([], null), undefined)
})

// 地址簿删除或其他页面修改时，以最新数据核对原编号，不能自动改送别处。
test('已选地址失效时禁止回退默认或唯一地址，重新选择后恢复', () => {
  assert.equal(resolveAddress([home, office], 2), office)
  assert.equal(resolveAddress([home], 2), undefined)
  assert.equal(resolveAddress([office], 1), undefined)
  assert.equal(resolveAddress([], 2), undefined)
  assert.equal(resolveAddress([home], 1), home)
  const edited = { ...office, detail: '新门牌' }
  assert.equal(resolveAddress([home, edited], 2), edited)
})
