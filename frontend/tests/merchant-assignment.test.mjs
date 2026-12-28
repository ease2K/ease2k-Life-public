import test from 'node:test'
import assert from 'node:assert/strict'
import { assignmentOptions } from '../apps/merchant-web/src/pages/dispatch/assignment.ts'

const task = { state: 'OFFERED', district: '420100', riderId: 1 }
const ready = { id: 2, online: true, status: 1, capacity: 2, active: 1, district: '420100' }

test('手动转派只提供其他在线、有余量、区县匹配的骑手', () => {
  const all = [ready, { ...ready, id: 3, district: '' }, { ...ready, id: 1 },
    { ...ready, id: 4, online: false }, { ...ready, id: 5, status: 0 },
    { ...ready, id: 6, active: 2 }, { ...ready, id: 7, district: '420200' }]
  assert.deepEqual(assignmentOptions(task, all).map(row => row.id), [2, 3])
})

test('刷新后剔除新接单骑手，已取餐、任务消失或未知状态禁止指派', () => {
  assert.deepEqual(assignmentOptions({ ...task, state: 'WAITING' }, [ready]), [ready])
  assert.deepEqual(assignmentOptions({ ...task, state: 'ACCEPTED', riderId: 2 }, [ready]), [])
  for (const state of ['PICKED', 'DONE', 'UNKNOWN']) {
    assert.deepEqual(assignmentOptions({ ...task, state }, [ready]), [])
  }
  assert.deepEqual(assignmentOptions(undefined, [ready]), [])
})
