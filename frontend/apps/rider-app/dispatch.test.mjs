import assert from 'node:assert/strict'
import test from 'node:test'
import { checkAccess, AccessDenied, api, fetchDesk, taskPath, remaining } from './src/dispatch.ts'

// 模拟员工登录后的身份与资格响应，只有本店骑手可到达改密或配送页。
test('店长、平台和普通员工不能进入骑手端，首次改密前同样校验资格', async t => {
  let role = 'OWNER'
  let mustChange = true
  let rider = false
  const requests = t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.equal(options.headers.get('token'), 'ticket')
    return Response.json({ code: 1, data: path === '/api/employee/me' ? { role, mustChange } : rider })
  })
  await assert.rejects(checkAccess('ticket'), AccessDenied)
  role = 'PLATFORM'
  await assert.rejects(checkAccess('ticket'), AccessDenied)
  assert.equal(requests.mock.callCount(), 2)
  role = 'STAFF'
  await assert.rejects(checkAccess('ticket'), AccessDenied)
  assert.equal(requests.mock.calls[3].arguments[0], '/api/employee/rider-access')
  rider = true
  assert.equal(await checkAccess('ticket'), 'password')
  mustChange = false
  assert.equal(await checkAccess('ticket'), 'desk')
})

test('工作台只读取本人任务，资格撤销或会话失效后拒绝显示', async t => {
  const signal = new AbortController().signal
  let response = { profile: { online: false }, tasks: [] }
  let status = 200
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.equal(path, '/api/dispatch/mine')
    assert.equal(options.cache, 'no-store')
    return Response.json({ code: 1, data: response }, { status })
  })
  assert.deepEqual(await fetchDesk('ticket', signal), response)
  response = {}
  await assert.rejects(fetchDesk('ticket', signal), AccessDenied)
  for (status of [401, 403]) await assert.rejects(fetchDesk('ticket', signal), AccessDenied)
})

// 只能按收到的版本推进一步，禁止因旧状态、网络延迟自动重试写入。
test('接拒单、取餐和送达提交当前任务版本，冲突只请求一次', async t => {
  const offer = { id: 37, revision: 4, state: 'OFFERED' }
  assert.equal(taskPath(offer, 'ACCEPT'), '/dispatch/mine/37?revision=4&action=ACCEPT')
  assert.equal(taskPath(offer, 'REJECT'), '/dispatch/mine/37?revision=4&action=REJECT')
  assert.throws(() => taskPath(offer, 'PICKUP'))
  const accepted = { ...offer, state: 'ACCEPTED', revision: 5 }
  assert.throws(() => taskPath(accepted, 'DELIVER'))
  assert.throws(() => taskPath(accepted, 'REJECT'))
  assert.equal(taskPath(accepted, 'PICKUP'), '/dispatch/mine/37?revision=5&action=PICKUP')
  const deliver = taskPath({ ...offer, state: 'PICKED', revision: 6 }, 'DELIVER')
  assert.equal(deliver, '/dispatch/mine/37?revision=6&action=DELIVER')
  const write = t.mock.method(globalThis, 'fetch', async () => Response.json({ code: 0, msg: '任务版本已变化' }))
  await assert.rejects(api(deliver, 'ticket', 'PUT'), /任务版本已变化/)
  assert.equal(write.mock.callCount(), 1)
  assert.equal(write.mock.calls[0].arguments[1].method, 'PUT')
})

test('页面恢复后按真实流逝时间计算剩余秒数，超时不显示负值', () => {
  assert.equal(remaining(120, 1000, 1000), 120)
  assert.equal(remaining(120, 1000, 67500), 54)
  assert.equal(remaining(120, 1000, 132000), 0)
  assert.equal(remaining(-2, 1000, 1000), 0)
})
