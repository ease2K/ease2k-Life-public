import test from 'node:test'
import assert from 'node:assert/strict'
import { permissionChange } from '../apps/merchant-web/src/pages/audit/permissions.ts'

test('核销独立授权、组合授权和撤销均显示真实权限', () => {
  assert.equal(permissionChange('0 → 8192'), '无权限 → 查看并核销到店券')
  assert.equal(permissionChange('12288 → 4096'), '调整库存、查看并核销到店券 → 调整库存')
  assert.equal(permissionChange('8192 → 0'), '查看并核销到店券 → 无权限')
})

test('保留历史整组权限，未知高位和无效数据不能显示为无权限', () => {
  assert.equal(permissionChange('6 → 32'), '订单全权、菜单全权 → 平台')
  assert.equal(permissionChange('16385 → 4294967296'), '工作台、未识别权限（16384） → 未识别权限（4294967296）')
  assert.equal(permissionChange(' → 1'), '权限记录异常 → 工作台')
  assert.equal(permissionChange('损坏'), '权限记录异常')
  assert.equal(permissionChange(), '—')
})
