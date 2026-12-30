import assert from 'node:assert/strict'
import test from 'node:test'
import { catalogRoot, cities, profileValue, regionPreview } from './src/catalog-data.ts'
import { api as businessApi, setPlatformTransport } from '../merchant-web/src/api/request.ts'
import { api, platformTransport, canApprove, decisionRequest, listPath, readSession, reportsPath, reviewUsersPath, routes, serviceRequest, sessionKey } from './src/platform.ts'

test('未确认平台身份和必须改密时，禁止直接进入商铺和审核页面', () => {
  for (const role of [undefined, 'STAFF', 'OWNER']) assert.deepEqual(routes({ role }), [])
  assert.deepEqual(routes({ role: 'PLATFORM', mustChange: true }), ['password'])
  assert.deepEqual(routes({ role: 'PLATFORM', mustChange: false }), ['overview', 'audience', 'merchants', 'trade', 'content', 'shops', 'submissions', 'categories', 'regions', 'blogs', 'comments', 'users', 'reports', 'vouchers', 'applications', 'appeals', 'performance', 'audit', 'password'])
})

test('商铺关键词不改变分页和服务筛选，待审队列单独查询', () => {
  const path = listPath('shops', 2, { keyword: ' 小店&街 ', city: ' ', service: 'NEW' })
  assert.equal(path, '/platform/shops?page=2&pageSize=10&keyword=%E5%B0%8F%E5%BA%97%26%E8%A1%97&service=NEW')
  assert.equal(listPath('applications', 2, { state: 'ALL' }, 50), '/platform/applications?page=2&pageSize=50&state=ALL')
  assert.equal(listPath('applications', 1, { state: 'PENDING' }), '/platform/applications?page=1&pageSize=10&state=PENDING')
})

test('首次开通创建账号，停用和恢复只切换服务，不重建店长', () => {
  const path = '/platform/shops/17/takeout'
  assert.deepEqual(serviceRequest({ id: 17, service: 'NEW' }, ' owner '), { path, method: 'POST', body: { username: 'owner' } })
  for (const service of ['ENABLED', 'DISABLED']) {
    assert.deepEqual(serviceRequest({ id: 17, service }, 'ignored'), { path, method: 'PUT', body: { enabled: service === 'DISABLED' } })
  }
  assert.throws(() => serviceRequest({ id: 17, service: 'UNKNOWN' }, ''))
})

test('驳回不提交先前填写的账号，空白审核意见不可提交', () => {
  assert.deepEqual(decisionRequest(3, false, ' 补充证明 ', 'old').body, { decision: 'REJECT', note: '补充证明' })
  assert.deepEqual(decisionRequest(3, true, '核实', 'staff'), {
    path: '/platform/applications/3/decision', method: 'POST', body: { decision: 'APPROVE', note: '核实', username: 'staff' },
  })
  assert.throws(() => decisionRequest(3, false, '  ', ''))
})

test('登录不携带历史凭证，旧请求无权清除新会话，当前会话失效通知界面退出', async t => {
  const session = { id: 1, token: 'current' }
  globalThis.sessionStorage = { getItem: key => key === sessionKey ? JSON.stringify(session) : null }
  globalThis.window = new EventTarget()
  t.after(() => { delete globalThis.sessionStorage; delete globalThis.window })
  let expired = 0
  window.addEventListener('review-admin-expired', () => expired++)
  const requests = []
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    requests.push([path, options.headers.get('token')])
    if (path.endsWith('/login')) return Response.json({ code: 1, data: session })
    return Response.json({ msg: '已失效' }, { status: requests.length === 3 ? 403 : 401 })
  })
  assert.deepEqual(readSession(), session)
  await api({ path: '/employee/login', method: 'POST' })
  await assert.rejects(api({ path: '/employee/me' }, 'old'), /已失效/)
  assert.equal(expired, 0)
  await assert.rejects(api({ path: '/employee/me' }), /已失效/)
  await assert.rejects(api({ path: '/employee/me' }), /已失效/)
  assert.equal(expired, 2)
  assert.deepEqual(requests.map(r => r[1]), [null, 'old', 'current', 'current'])
})

// 资料表单可能带入只读统计字段，提交时只提取可编辑值。
test('资料处理保留零均价、区分未填价格并规范多张图片', () => {
  const form = new FormData()
  form.set('score', '5')
  form.set('images', '/a.png\n /b.png, /c.png')
  form.set('x', '114.28741')
  assert.equal(profileValue(form).avgPrice, null)
  form.set('avgPrice', '0')
  const result = profileValue(form)
  assert.equal(result.avgPrice, 0)
  assert.equal(result.x, 114.28741)
  assert.equal(result.images, '/a.png,/b.png,/c.png')
  assert.equal('score' in result, false)
})

test('同名商圈按城市隔离，整市操作包含未标注商圈的店铺', () => {
  const result = cities([
    { city: '武汉', area: '中心', count: 3 }, { city: '天津', area: '中心', count: 2 },
    { city: '武汉', area: '', count: 4 },
  ])
  assert.deepEqual(result.map(group => [group.city, group.count, group.areas.length]), [['武汉', 7, 2], ['天津', 2, 1]])
})

test('目录模块的资源地址与平台控制器一致', () => {
  assert.deepEqual(['/shops/25', '/categories', '/regions'].map(path => catalogRoot + path), [
    '/platform/catalog/shops/25', '/platform/catalog/categories', '/platform/catalog/regions',
  ])
})

test('用户目录保留筛选与页码，昵称中的特殊字符不会覆盖举报条件', () => {
  assert.equal(reviewUsersPath('', false, 2, 'false'), '/platform/review-users?page=2&banned=false')
  assert.equal(reviewUsersPath(' ', false, 1), '/platform/review-users?page=1')
  assert.equal(reviewUsersPath(' A&B ', true, 2), '/platform/review-users?page=2&keyword=A%26B&reportedOnly=true')
})

test('举报记录按作者和状态分页，空作者查询全体', () => {
  assert.equal(reportsPath('PENDING', ' 4 ', 2), '/platform/review-reports?state=PENDING&page=2&author=4')
  assert.equal(reportsPath('HIDDEN', '', 1), '/platform/review-reports?state=HIDDEN&page=1')
})

test('整市预览按服务端去市后缀，包含未标注商圈，拒绝原地迁移', () => {
  const source = { city: '武汉', area: '', count: 7 }
  const rows = [{ city: '天津', area: '', count: 2 }, { city: '天津', area: '中心', count: 3 }]
  assert.equal(regionPreview(rows, source, true, ' 武汉市 ', ''), undefined)
  assert.deepEqual(regionPreview(rows, source, true, '天津市', '忽略'), { city: '天津', area: '', existing: 5, total: 12 })
})

test('商圈预览只统计目标城市同名商圈，新增目标从零起算', () => {
  const source = { city: '武汉', area: '中心', count: 4 }
  const rows = [source, { city: '天津', area: '中心', count: 2 }]
  assert.equal(regionPreview(rows, source, false, '天津', ' '), undefined)
  assert.equal(regionPreview(rows, source, false, '天津市', ' 中心 ').total, 6)
  assert.equal(regionPreview(rows, source, false, '武汉', '新区').total, 4)
})

test('已绑定的商家沿用注册账号，顾客渠道申请只能驳回', () => {
  const shop = { id: 17, service: 'NEW', merchantUsername: 'merchant17' }
  const request = serviceRequest(shop, 'ignored')
  assert.deepEqual(request, { path: '/platform/shops/17/takeout', method: 'POST', body: {} })
  const applicant = { ...shop, applicantIsMerchant: true }
  assert.equal(canApprove(applicant), true)
  assert.deepEqual(decisionRequest(3, true, ' 已核实 ', 'ignored', applicant).body,
    { decision: 'APPROVE', note: '已核实' })
  for (const other of [shop, { ...shop, applicantIsMerchant: false }]) {
    assert.equal(canApprove(other), false)
    assert.throws(() => decisionRequest(3, true, '核实', 'ignored', other), /商家账号/)
    assert.deepEqual(decisionRequest(3, false, '请重新申请', 'ignored', other).body,
      { decision: 'REJECT', note: '请重新申请' })
  }
})

test('经营、申诉、日志和店长操作共用平台会话，翻页参数和裁决请求保持原样', async t => {
  const session = { id: 13, token: 'platform-only' }
  globalThis.sessionStorage = { getItem: key => {
    assert.equal(key, sessionKey)
    return JSON.stringify(session)
  } }
  t.after(() => { delete globalThis.sessionStorage })
  const requests = []
  t.mock.method(globalThis, 'fetch', async (path, init) => {
    assert.equal(init.headers.get('token'), session.token)
    assert.equal(init.cache, 'no-store')
    requests.push([path, init.method, init.body])
    return Response.json({ code: 1, data: [] })
  })
  setPlatformTransport(platformTransport)
  const body = { decision: 'REJECT', note: '已核实' }
  await businessApi('/platform/shops/performance', { query: { days: 30 } })
  await businessApi('/audit', { query: { actor: 'A&B', page: 1, pageSize: 20, action: '' } })
  await businessApi('/platform/refunds/819/decision', { method: 'POST', body })
  await businessApi('/platform/shops/31/owners/11/reset-password', { method: 'POST' })
  assert.deepEqual(requests, [
    ['/api/platform/shops/performance?days=30', 'GET', undefined],
    ['/api/audit?actor=A%26B&page=1&pageSize=20', 'GET', undefined],
    ['/api/platform/refunds/819/decision', 'POST', JSON.stringify(body)],
    ['/api/platform/shops/31/owners/11/reset-password', 'POST', undefined],
  ])
})
