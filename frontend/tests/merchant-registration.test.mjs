import assert from 'node:assert/strict'
import test from 'node:test'
import { enterStore, expiredEvent, logoutMerchant, merchantApi, merchantKey } from '../apps/merchant-web/src/pages/registration/merchantApi.ts'

// 模拟同一标签页切换账号，避免读取真实会话或调用后端。
function mockSession(t) {
  const values = new Map([[merchantKey, 'merchant'], ['token', 'customer']])
  for (const [key, value] of Object.entries({
    sessionStorage: { getItem: k => values.get(k), removeItem: k => values.delete(k) },
    window: new EventTarget(),
  })) {
    const old = Object.getOwnPropertyDescriptor(globalThis, key)
    t.after(() => old ? Object.defineProperty(globalThis, key, old) : delete globalThis[key])
    Object.defineProperty(globalThis, key, { configurable: true, value })
  }
  return values
}

test('注册不附带其他身份，提交店铺只发送商家令牌，重名提示保留', async t => {
  mockSession(t)
  const fetch = t.mock.method(globalThis, 'fetch', async url => url === '/merchant-api/register'
    ? Response.json({ success: true, data: 'merchant' })
    : Response.json({ success: false, errorMsg: '店名已被占用' }))
  const token = await merchantApi('', 'register', { method: 'POST', body: { username: 'shop' } })
  assert.equal(token, 'merchant')
  assert.deepEqual([...fetch.mock.calls[0].arguments[1].headers], [['content-type', 'application/json']])
  await assert.rejects(merchantApi(token, 'submit', { method: 'POST', body: { name: '同名店' } }), /店名已被占用/)
  const [url, request] = fetch.mock.calls[1].arguments
  assert.equal(url, '/merchant-api/submit')
  assert.equal(request.method, 'POST')
  assert.deepEqual([...request.headers], [['content-type', 'application/json'], ['x-merchant-token', token]])
})

test('旧会话迟到的 401 不清除新令牌，当前会话过期只退出商家', async t => {
  const values = mockSession(t)
  let expired = 0
  window.addEventListener(expiredEvent, () => expired++)
  const fetch = t.mock.method(globalThis, 'fetch', async () => new Response(null, { status: 401 }))
  const old = merchantApi('merchant', 'me')
  values.set(merchantKey, 'next')
  await assert.rejects(old)
  assert.equal(expired, 0)
  assert.equal(values.get(merchantKey), 'next')
  await assert.rejects(merchantApi('merchant', 'profile', { method: 'PUT' }), /登录已变更/)
  assert.equal(fetch.mock.callCount(), 1)
  await assert.rejects(merchantApi('next', 'me'))
  assert.equal(expired, 1)
  assert.equal(values.has(merchantKey), false)
  assert.equal(values.get('token'), 'customer')
})


// 模拟已获准的独立商家直接进入外卖，浏览器没有权力选择门店或员工编号。
test('商家进入经营只提交当前令牌，不提交密码、账号或店铺编号', async t => {
  const values = mockSession(t)
  const session = { id: 8, token: 'employee', userName: 'shop', name: 'shop' }
  const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json({ success: true, data: session }))
  assert.deepEqual(await enterStore('merchant'), { ...session, linked: true })
  const [url, request] = fetch.mock.calls[0].arguments
  assert.equal(url, '/merchant-api/enter')
  assert.equal(request.method, 'POST')
  assert.equal(request.body, undefined)
  assert.deepEqual([...request.headers], [['x-merchant-token', 'merchant']])
  assert.equal(values.get(merchantKey), 'merchant')
  await assert.rejects(enterStore('other'), /登录已变更/)
  assert.equal(fetch.mock.callCount(), 1)
})

// 请求在退出前已发出，迟到的成功不能重新激活已注销的经营身份。
test('退出商家后忽略迟到的经营凭证，保留独立的顾客账号', async t => {
  const values = mockSession(t)
  const fetch = t.mock.method(globalThis, 'fetch', async url => url === '/merchant-api/enter'
    ? Response.json({ success: true, data: { id: 8, token: 'employee' } })
    : Response.json({ success: true }))
  const pending = enterStore('merchant')
  logoutMerchant()
  assert.equal(values.has(merchantKey), false)
  assert.equal(values.get('token'), 'customer')
  const [url, request] = fetch.mock.calls[1].arguments
  assert.equal(url, '/merchant-api/logout')
  assert.equal(request.method, 'POST')
  assert.deepEqual([...request.headers], [['x-merchant-token', 'merchant']])
  await assert.rejects(pending, /登录已变更/)
  logoutMerchant()
  assert.equal(fetch.mock.callCount(), 2)
})

test('经营凭证缺失或商铺停用时不能进入经营', async t => {
  mockSession(t)
  const replies = [{ success: true, data: { id: 8 } }, { success: false, errorMsg: '商铺停用' }]
  t.mock.method(globalThis, 'fetch', async () => Response.json(replies.shift()))
  await assert.rejects(enterStore('merchant'), /未收到有效的经营凭证/)
  await assert.rejects(enterStore('merchant'), /商铺停用/)
})

// 骑手端与平台端独立之后，店长仍可进行自配送派单和本店审计。
test('门店导航只保留店长与员工功能，平台角色无门店权限', async () => {
  const { nav, navItem, hasPermission } = await import('../apps/merchant-web/src/router/navigation.ts')
  const allowed = access => nav.filter(i => hasPermission(access, i.permission)).map(i => i.path)
  const owner = allowed({ role: 'OWNER', admin: true, permissions: [] })
  assert.ok(owner.includes('/dispatch'))
  assert.ok(owner.includes('/audit'))
  assert.ok(owner.includes('/refunds'))
  assert.deepEqual(allowed({ role: 'PLATFORM', admin: true, permissions: ['ORDER_VIEW'] }), [])
  assert.deepEqual(allowed({ role: 'STAFF', admin: false, permissions: ['ORDER_VIEW'] }), ['/order', '/reviews', '/inform'])
  for (const path of ['/rider', '/applications', '/shops', '/performance', '/appeals']) {
    assert.equal(navItem(path), undefined)
  }
})
