import test from 'node:test'
import assert from 'node:assert/strict'
import { destinations } from '../packages/admin-ui/navigation.ts'

const items = [
  { label: '订单管理', path: '/order', group: '营业' },
  { label: '查看待接单', path: '/order?status=2', group: '快捷操作' },
]

test('权限收回后，最近访问不能恢复已移除的入口', () => {
  assert.deepEqual(destinations(items, ['/employee', '/order?status=2'], ''), [items[1], items[0]])
  assert.deepEqual(destinations(items, ['/employee'], 'employee'), [])
})

test('支持组合搜索分组和名称，原始导航顺序不变', () => {
  assert.deepEqual(destinations(items, [], ' 快捷  待接单 '), [items[1]])
  assert.deepEqual(destinations(items, [], 'ORDER'), items)
})
