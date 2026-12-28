// 按审计写入时的位序解释历史整组授权。平台和店长是独立角色位，核销不属于订单权限。
const permissionNames = ['工作台', '订单全权', '菜单全权', '报表', '营业开关', '平台', '店长',
  '查看订单', '处理订单', '拒单取消', '查看菜单', '编辑菜单', '调整库存', '查看并核销到店券']

function describeMask(value: string) {
  if (!/^\d+$/.test(value)) return '权限记录异常'
  const mask = BigInt(value)
  const labels: string[] = permissionNames.filter((_, bit) => mask & (1n << BigInt(bit)))
  // 新版本的未知位不能被误报为无权限，也不能截断成低位权限。
  const unknown = mask & (-1n << BigInt(permissionNames.length))
  if (unknown) labels.push('未识别权限（' + unknown + '）')
  return labels.join('、') || '无权限'
}

export function permissionChange(detail?: string) {
  if (!detail) return '—'
  const values = detail.split('→')
  return values.length === 2 ? values.map(value => describeMask(value.trim())).join(' → ') : '权限记录异常'
}
