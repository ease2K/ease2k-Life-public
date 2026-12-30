import { useCallback, useState } from 'react'
import { Confirm, dateText, ErrorNotice, Modal, useResource } from '../../merchant-web/src/components/common/ui'
import { ResetPassword } from '../../merchant-web/src/pages/employee/EmployeesPage'
import { api, type Shop } from './platform'

type Owner = {
  id: number; username: string; enabled: boolean; lastLogin?: string; lastIp?: string
  mustChange: boolean; linked: boolean
}

// 店铺停用时仍允许管理员处理外卖账号，商家自设的密码不经员工重置接口。
export default function Owners({ shop, close }: { shop: Shop; close: () => void }) {
  const path = '/platform/shops/' + shop.id + '/owners'
  const owners = useResource(useCallback((signal: AbortSignal) => api<Owner[]>({ path, signal }), [path]))
  const [selected, select] = useState<{ owner: Owner; action: 'status' | 'reset' | 'revoke' }>()
  const cancel = () => select(undefined)
  const done = () => { cancel(); owners.reload() }

  if (selected) {
    const { owner, action } = selected
    const url = path + '/' + owner.id
    if (action === 'reset' && !owner.linked) return <ResetPassword username={owner.username}
      path={url + '/reset-password'} onClose={done} />
    if (action === 'revoke') return <Confirm title="强制下线"
      detail={`确认结束「${owner.username}」在所有设备上的外卖管理会话？账号仍可重新登录。`}
      action={() => api({ path: url + '/revoke', method: 'POST' })} onClose={cancel} onDone={done} />
    const label = owner.enabled ? '禁用' : '启用'
    return <Confirm title={label + '外卖店长权限'}
      detail={`确认${label}「${shop.name}」店长 ${owner.username} 的外卖管理权限？员工和门店营业状态不受影响。`}
      action={() => api({ path: url + '/status', method: 'PUT', body: { enabled: !owner.enabled } })}
      onClose={cancel} onDone={done} />
  }
  return <Modal title="店长账号" onClose={close}>
    <strong>{shop.name} · #{shop.id}</strong>
    {owners.loading && <p role="status">正在加载账号…</p>}
    <ErrorNotice message={owners.error} retry={owners.reload} />
    {owners.data?.length === 0 && <p>未找到店长账号，请核对门店初始化记录。</p>}
    {owners.data?.map(owner => <section className="owner-account" key={owner.id}>
      <strong>{owner.username}</strong> · {owner.enabled ? '已启用' : '已禁用'}
      {owner.linked && <small>使用商家注册账号登录，无需另设店长密码。</small>}
      <small>{owner.lastLogin ? `最近登录 ${dateText(owner.lastLogin)} · ${owner.lastIp ?? '未知地址'}` : '尚未登录'}
        {owner.mustChange && ' · 待改密'}</small>
      <div className="inline-actions">
        <button className="link" onClick={() => select({ owner, action: 'revoke' })}>强制下线</button>
        {!owner.linked && <button className="link" onClick={() => select({ owner, action: 'reset' })}>重置密码</button>}
        <button className={owner.enabled ? 'danger' : 'link'} onClick={() => select({ owner, action: 'status' })}>
          {owner.enabled ? '禁用' : '启用'}</button>
      </div>
    </section>)}
    <p className="muted">如需暂停全店接单，请在商铺管理中停用外卖服务。</p>
  </Modal>
}
