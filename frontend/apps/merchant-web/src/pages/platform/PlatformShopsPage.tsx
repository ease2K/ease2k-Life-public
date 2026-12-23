import { useCallback, useState } from 'react'
import type { FormEvent } from 'react'
import { RefreshCw, Search } from 'lucide-react'
import { api } from '../../api'
import { dateText, Confirm, ErrorNotice, Field, FormActions, Modal, PageState, Pagination, Status, Table, useOperation, usePage, useResource } from '../../components/common/ui'
import { InitialPasswordDialog, ResetPassword, Revoke } from '../employee/EmployeesPage'

const labels = { NEW: '未开通', ENABLED: '已开通', DISABLED: '已停用' }
const business = { OPEN: '营业中', CLOSED: '打烊', UNKNOWN: '暂不可用' }
const path = '/platform/shops'
type Shop = {
  id: number
  name: string
  city: string
  address: string
  service: keyof typeof labels
  business?: keyof typeof business
}

export default function PlatformShops() {
  const list = usePage<Shop>(path)
  const [directory, setDirectory] = useState<Shop>()
  const [shop, select] = useState<Shop>()
  const [created, setCreated] = useState<{ username: string; initialPassword: string }>()
  const stop = shop?.service === 'ENABLED'

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    list.filter({ keyword: String(values.get('keyword')).trim(), city: String(values.get('city')).trim(), service: String(values.get('service')) })
  }

  function done() {
    select(undefined)
    list.reload()
  }

  return <section className="panel directory-list">
    <div className="toolbar">
      <form className="filters" onSubmit={search} onReset={() => list.filter({})}>
        <Field label="商铺"><input name="keyword" maxLength={128} placeholder="名称、编号或地址" /></Field>
        <Field label="城市"><input name="city" maxLength={64} placeholder="例如武汉" /></Field>
        <Field label="外卖服务"><select name="service">
          <option value="ALL">全部状态</option>
          {Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></Field>
        <button className="button primary"><Search size={16} />查询</button>
        <button type="reset" className="text-button">重置</button>
      </form>
      <button className="button" onClick={list.reload} disabled={list.loading}><RefreshCw size={16} />刷新</button>
    </div>
    <Table headers={['编号', '商铺名称', '城市', '门店地址', '外卖服务', '营业状态', '操作']}>
      {list.data?.records.map((row) => <tr key={row.id}>
        <td>{row.id}</td><td><strong>{row.name}</strong></td><td>{row.city}</td><td>{row.address}</td>
        <td><Status active={row.service === 'ENABLED'}>{labels[row.service]}</Status></td>
        <td>{row.business ? business[row.business] : '—'}</td>
        <td><div className="row-actions">
          {row.service !== 'NEW' && <button className="text-button" onClick={() => setDirectory(row)}>店长账号</button>}
          <button className={'text-button' + (row.service === 'ENABLED' ? ' danger' : '')}
          onClick={() => select(row)}>{row.service === 'NEW' ? '开通外卖' : row.service === 'ENABLED' ? '停用服务' : '恢复服务'}</button></div></td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} />
    {list.data && <Pagination {...list} total={list.data.total} />}
    {directory && <Owners shop={directory} onClose={() => setDirectory(undefined)} />}
    {shop && (shop.service === 'NEW'
      ? <Activate shop={shop} onClose={() => select(undefined)} onDone={(credentials) => { done(); setCreated(credentials) }} />
      : <Confirm title={stop ? '停用外卖服务' : '恢复外卖服务'}
        detail={stop ? `确认停用「${shop.name}」？顾客入口将隐藏，商户后台暂停访问。账号、菜单和订单将保留。有未完成订单时无法停用。`
          : `确认恢复「${shop.name}」？原店长账号、菜单和库存将继续使用，顾客入口按当前营业状态显示。`}
        action={() => api(`${path}/${shop.id}/takeout`, { method: 'PUT', body: { enabled: !stop } })}
        onClose={() => select(undefined)} onDone={done} />)}
    {created && <InitialPasswordDialog {...created} onClose={() => setCreated(undefined)} />}
  </section>
}

// 只在创建成功后的弹窗显示初始密码，不放进列表缓存或浏览器存储。
function Activate({ shop, onClose, onDone }: {
  shop: Shop; onClose: () => void; onDone: (credentials: { username: string; initialPassword: string }) => void
}) {
  const operation = useOperation()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const username = String(new FormData(event.currentTarget).get('username')).trim()
    void operation.run(async () => {
      const result = await api<{ initialPassword: string }>(`${path}/${shop.id}/takeout`, { method: 'POST', body: { username } })
      onDone({ username, initialPassword: result.initialPassword })
    })
  }

  return <Modal title="开通外卖服务" onClose={onClose} busy={operation.busy}>
    <form className="form" onSubmit={submit}>
      <strong>{shop.name} · #{shop.id}</strong>
      <p>{shop.city} · {shop.address}</p>
      <Field label="店长账号"><input name="username" required autoComplete="off" minLength={4} maxLength={20}
        pattern="[A-Za-z][A-Za-z0-9_]{3,19}" placeholder="字母开头，4 至 20 位字母、数字或下划线" /></Field>
      <p className="muted">新店默认为打烊。请保存下一步显示的初始密码，店长登录后可配置菜单并开始营业。</p>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={onClose} busy={operation.busy} label="确认开通" />
    </form>
  </Modal>
}

type Owner = { id: number; username: string; enabled: boolean; lastLogin?: string; lastIp?: string; mustChange: boolean }

// 账号停用只影响店长本人。服务暂停期间平台仍可找回店长账号。
function Owners({ shop, onClose }: { shop: Shop; onClose: () => void }) {
  const url = `${path}/${shop.id}/owners`
  const load = useCallback((signal: AbortSignal) => api<Owner[]>(url, { signal }), [url])
  const owners = useResource(load)
  const [revoke, setRevoke] = useState<Owner>()
  const [reset, setReset] = useState<Owner>()
  const [change, setChange] = useState<Owner>()
  if (revoke) return <Revoke username={revoke.username} path={`${url}/${revoke.id}/revoke`} onClose={() => setRevoke(undefined)} />
  if (reset) return <ResetPassword username={reset.username} path={`${url}/${reset.id}/reset-password`}
    onClose={() => { setReset(undefined); owners.reload() }} />
  if (change) {
    const action = change.enabled ? '禁用' : '启用'
    return <Confirm title={`${action}店长账号`}
      detail={`确认${action}「${shop.name}」的店长账号 ${change.username}？员工账号和门店营业状态不受影响。`}
      action={() => api(`${url}/${change.id}/status`, { method: 'PUT', body: { enabled: !change.enabled } })}
      onDone={() => { setChange(undefined); owners.reload() }} onClose={() => setChange(undefined)} />
  }
  return <Modal title="店长账号" onClose={onClose}>
    <div className="form">
      <strong>{shop.name} · #{shop.id}</strong>
      {owners.loading && <p className="life-loading" role="status">正在加载账号…</p>}
      <ErrorNotice message={owners.error} retry={owners.reload} />
      {owners.data?.length === 0 && <p>未找到店长账号，请核对门店初始化记录。</p>}
      {owners.data?.map(owner => <div key={owner.id}>
        <p className="muted">{owner.lastLogin ? `最近登录 ${dateText(owner.lastLogin)} · ${owner.lastIp}` : '尚未登录'}
          {owner.mustChange && ' · 待改密'}</p>
        <div className="row-actions">
          <strong>{owner.username}</strong>
          <Status active={owner.enabled}>{owner.enabled ? '已启用' : '已禁用'}</Status>
          <button className="text-button" onClick={() => setRevoke(owner)}>强制下线</button>
          <button className="text-button" onClick={() => setReset(owner)}>重置密码</button>
          <button className={owner.enabled ? 'text-button danger' : 'text-button'}
            onClick={() => setChange(owner)}>{owner.enabled ? '禁用' : '启用'}</button>
        </div>
      </div>)}
      <p className="muted">账号状态与外卖服务独立。需要暂停全店接单时，请使用商铺管理的停用服务。</p>
    </div>
  </Modal>
}
