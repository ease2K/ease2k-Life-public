import type { FormEvent } from 'react'
import { Search } from 'lucide-react'
import { dateText, Field, PageState, Pagination, Table, usePage } from '../../components/common/ui'

// 只展示服务端定义的操作类型和数值变化，不渲染请求正文。
const labels: Record<string, string> = {
  ONBOARD_APPROVE: '通过入驻申请', ONBOARD_REJECT: '驳回入驻申请',
  REFUND_APPROVE: '商家同意退款', REFUND_REJECT: '商家拒绝退款',
  APPEAL_APPROVE: '平台同意退款', APPEAL_REJECT: '平台驳回申诉',
  CAMPAIGN_CREATE: '新建活动', CAMPAIGN_EDIT: '编辑活动', CAMPAIGN_PUBLISH: '发布活动',
  CAMPAIGN_PAUSE: '暂停发券', CAMPAIGN_RESUME: '恢复发券', CAMPAIGN_STOP: '停止发券',
  STORE_RULES_V1: '经营配置', SHOP_OPEN: '开通商铺', SHOP_DISABLE: '停用商铺', SHOP_RESUME: '恢复商铺',
  ACCOUNT_CREATE: '创建账号', ACCOUNT_DISABLE: '禁用账号', ACCOUNT_ENABLE: '启用账号', ACCOUNT_DELETE: '删除账号',
  PERMISSIONS: '调整权限', REVOKE: '强制下线', PASSWORD_RESET: '重置密码', PASSWORD_CHANGE: '本人改密',
  DISH_PRICE: '菜品调价', SETMEAL_PRICE: '套餐调价', STOCK: '库存调整', ORDER_CANCEL: '订单取消或拒单', REFUND: '退款',
}
type Entry = {
  id: number; shopId: number; actorId?: number; username?: string; action: string
  targetId: string; detail?: string; occurredAt: string
}

// 历史掩码中保留整组授权，按写入时的含义解释。
function permissions(value: string) {
  const names = ['工作台', '订单全权', '菜单全权', '报表', '营业开关', '平台', '店长',
    '查看订单', '处理订单', '拒单取消', '查看菜单', '编辑菜单', '调整库存']
  return names.filter((_, bit) => Number(value) & (1 << bit)).join('、') || '无权限'
}

// 配置记录以最后一笔旧订单为边界，费用分别按分、分、整元保存。
function describeRules(value: string) {
  const [minimum, delivery, packing, opens, closes, districts] = value.split('|')
  return `起送 ¥${Number(minimum) / 100}，配送 ¥${Number(delivery) / 100}，打包 ¥${packing}/份，${opens}–${closes}，${districts || '不限区域'}`
}

export default function Audit({ platform }: { platform: boolean }) {
  const list = usePage<Entry>('/audit')
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const filters: Record<string, string> = {}
    new FormData(event.currentTarget).forEach((value, key) => {
      if (String(value).trim()) filters[key] = String(value).trim()
    })
    list.filter(filters)
  }
  return <section className="panel directory-list">
    <form className="filters" onSubmit={search} onReset={() => list.filter({})}>
      {platform && <Field label="商铺编号"><input name="shopId" type="number" min="1" /></Field>}
      <Field label="操作人"><input name="actor" maxLength={64} placeholder="账号或员工编号" /></Field>
      <Field label="操作类型"><select name="action"><option value="">全部操作</option>
        {Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></Field>
      <Field label="开始日期"><input name="from" type="date" /></Field>
      <Field label="结束日期"><input name="to" type="date" /></Field>
      <button className="button primary"><Search size={16} />查询</button>
      <button type="reset" className="text-button">重置</button>
    </form>
    <Table headers={['时间', '商铺', '操作人', '操作类型', '对象编号', '变更内容']}>
      {list.data?.records.map(row => <tr key={row.id}>
        <td>{dateText(row.occurredAt)}</td><td>{row.shopId ? '#' + row.shopId : '平台'}</td>
        <td>{row.actorId ? `${row.username ?? '账号'} #${row.actorId}` : '非后台操作'}</td>
        <td>{labels[row.action] ?? row.action}</td><td>{row.targetId}</td>
        <td>{row.action === 'STORE_RULES_V1' && row.detail ? describeRules(row.detail) : row.action === 'PERMISSIONS' ? row.detail?.split(' → ').map(permissions).join(' → ')
          : row.detail?.replace(/^dish /, '菜品 ').replace(/^setmeal /, '套餐 ') ?? '—'}</td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} />
    {list.data && <Pagination {...list} total={list.data.total} />}
  </section>
}
