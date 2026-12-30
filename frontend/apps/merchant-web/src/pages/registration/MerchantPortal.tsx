import { ThemePicker } from '@life/admin-ui'
import { useCallback, useState } from 'react'
import { Brand } from '../../components/common/Brand'
import { ErrorNotice, Status, useResource } from '../../components/common/ui'
import { merchantApi, type StoreSession } from './merchantApi'
import { ShopEditor, type Merchant } from './ShopEditor'
import { TakeoutApplication } from './TakeoutApplication'
import './portal.css'

export default function MerchantPortal({ token, logout, enter }: {
  token: string; logout: () => void; enter: (session: StoreSession) => void
}) {
  const account = useResource(useCallback((signal: AbortSignal) => merchantApi<Merchant>(token, 'me', { signal }), [token]))
  const [editing, edit] = useState(false)
  const [notice, setNotice] = useState('')
  const me = account.data

  function refresh(message = '') {
    setNotice(message)
    edit(false)
    account.reload()
    window.scrollTo(0, 0)
  }

  return <main className="merchant-portal">
    <header>
      <Brand />
      <div className="merchant-actions">
        <ThemePicker />
        <span>{me?.username}</span>
        <button className="text-button" onClick={logout}>退出登录</button>
      </div>
    </header>
    <ErrorNotice message={account.error} retry={account.reload} />
    {account.loading && <p role="status">正在查询开店进度…</p>}
    {me && (editing || me.state === -1
      ? <ShopEditor token={token} me={me} cancel={() => edit(false)}
          done={() => refresh(me.state === 0 ? '店铺资料已保存。' : '开店申请已提交，请等待平台审核。')} />
      : <>
        {notice && <p className="life-success" role="status">{notice}</p>}
        <section className="panel merchant-detail">
          <div className="merchant-actions">
            <Status active={me.state === 0} pending={me.state === 2}>
              {me.state === 0 ? '已公开' : me.state === 2 ? '待审核' : '已驳回'}
            </Status>
            <button className="text-button" onClick={() => refresh()}>刷新进度</button>
          </div>
          <h1>{me.profile?.name}</h1>
          {me.profile && <p>{me.profile.city} {me.profile.area} {me.profile.address}</p>}
          {me.profile?.openHours && <p>营业时间　{me.profile.openHours}</p>}
          {me.state === 2 && <p className="muted">通过审核后，顾客就能在点评搜索到你的店铺。</p>}
          {me.reason && <p>审核意见　{me.reason}</p>}
          {me.state !== 2 && <button className="button primary" onClick={() => edit(true)}>
            {me.state === 3 ? '修改并重新申请' : '编辑店铺资料'}
          </button>}
        </section>
        {me.state === 0 && <TakeoutApplication token={token} phone={me.phone} enter={enter} />}
      </>)}
  </main>
}
