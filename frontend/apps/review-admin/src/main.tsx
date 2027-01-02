import { Fragment, lazy, Suspense, useEffect, useState, type FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { History, MessageSquare, TrendingUp, ChartNoAxesCombined, ClipboardCheck, BookOpen, Flag, Ticket, Users, MessagesSquare, MapPinned, Tags, KeyRound, LogOut, Store } from 'lucide-react'
import { api, message, platformTransport, readSession, routes, sessionKey, type Access, type Session } from './platform'
import { ThemePicker, QuickNav, NavDrawer, ViewState } from '@life/admin-ui'
import { setPlatformTransport } from '@ease2k/merchant-web/platform-transport'
import '@life/shared-theme'
import './style.css'

// 页面只复用展示和交互，所有请求持有当前平台会话。
setPlatformTransport(platformTransport)
// 管理端业务模块按导航按需加载，减轻首屏加载开销。
const Business = lazy(() => import('./Business'))
const Analytics = lazy(() => import('./analytics/Analytics'))
const Directory = lazy(() => import('./Directory'))
const Vouchers = lazy(() => import('./Vouchers'))
const Reports = lazy(() => import('./Reports'))
const ReviewUsers = lazy(() => import('./ReviewUsers'))
const Moderation = lazy(() => import('./Moderation'))
const Categories = lazy(() => import('./Catalog').then(m => ({ default: m.Categories })))
const Regions = lazy(() => import('./Catalog').then(m => ({ default: m.Regions })))
const analysis = [
  { id: 'overview', title: '运营概览', icon: ChartNoAxesCombined },
  { id: 'audience', title: '用户分析', icon: Users },
  { id: 'merchants', title: '商户分析', icon: Store },
  { id: 'trade', title: '交易分析', icon: Ticket },
  { id: 'content', title: '内容分析', icon: BookOpen },
]
const menu = [
  ...analysis,
  { id: 'shops', title: '商铺管理', icon: Store },
  { id: 'submissions', title: '新店审核', icon: ClipboardCheck },
  { id: 'categories', title: '分类管理', icon: Tags },
  { id: 'regions', title: '城市与区域', icon: MapPinned },
  { id: 'blogs', title: '笔记审核', icon: BookOpen },
  { id: 'comments', title: '评论审核', icon: MessagesSquare },
  { id: 'users', title: '用户管理', icon: Users },
  { id: 'reports', title: '举报处理', icon: Flag },
  { id: 'vouchers', title: '到店券管理', icon: Ticket },
  { id: 'applications', title: '外卖开通审核', icon: ClipboardCheck },
  { id: 'appeals', title: '售后申诉', icon: MessageSquare },
  { id: 'performance', title: '经营看板', icon: TrendingUp },
  { id: 'audit', title: '操作日志', icon: History },
  { id: 'password', title: '修改密码', icon: KeyRound },
]

function Brand() {
  return <div className="brand"><img src="/favicon.svg" alt="" />ease2k Life</div>
}

function App() {
  const [session, setSession] = useState(readSession)
  const [access, setAccess] = useState<Access>()
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [hash, setHash] = useState(location.hash)

  function logout(reason: string) {
    sessionStorage.removeItem(sessionKey)
    setSession(null)
    setAccess(undefined)
    setError(reason)
    location.hash = ''
  }

  useEffect(() => {
    const change = () => setHash(location.hash)
    const expired = () => logout('登录已过期或权限已变更，请重新登录')
    window.addEventListener('hashchange', change)
    window.addEventListener('review-admin-expired', expired)
    return () => {
      window.removeEventListener('hashchange', change)
      window.removeEventListener('review-admin-expired', expired)
    }
  }, [])

  useEffect(() => {
    if (!session) return
    let request: AbortController | undefined
    async function verify() {
      request?.abort()
      const current = new AbortController()
      request = current
      try {
        const result = await api<Access>({ path: '/employee/me', signal: current.signal })
        if (current.signal.aborted) return
        if (result?.role !== 'PLATFORM') return logout('仅限平台管理员登录，门店账号请使用商家后台')
        setAccess(result)
        setError('')
      } catch (failure) {
        if (!current.signal.aborted && readSession()) {
          setAccess(undefined)
          setError(message(failure))
        }
      }
    }
    void verify()
    window.addEventListener('focus', verify)
    const timer = setInterval(() => { if (!document.hidden) void verify() }, 30000)
    return () => {
      request?.abort()
      window.removeEventListener('focus', verify)
      clearInterval(timer)
    }
  }, [session])

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      const username = String(data.get('username')).trim()
      if (!username) throw new Error('请输入平台账号')
      const result = await api<Session>({ path: '/employee/login', method: 'POST', body: { username, password: data.get('password') } })
      if (!result?.token || !result.id) throw new Error('登录信息不完整，请重新登录')
      const next = { id: result.id, token: result.token, userName: username }
      sessionStorage.setItem(sessionKey, JSON.stringify(next))
      setSession(next)
    } catch (failure) {
      setError(message(failure))
    } finally {
      setBusy(false)
    }
  }

  if (!session || !access) return <main className="entry">
    <section className="admin-entry"><div className="life-entry-head"><Brand /><ThemePicker /></div><h1>平台管理后台</h1>
      {error && <p className="life-error" role="alert">{error}</p>}
      {session ? error ? <div className="actions">
        <button onClick={() => setSession(readSession())}>重试</button>
        <button onClick={() => logout('')}>返回登录</button>
      </div> : <p role="status">正在核验平台权限…</p> :
        <form onSubmit={login}>
          <label>平台账号<input name="username" autoComplete="username" required /></label>
          <label>密码<input type="password" name="password" autoComplete="current-password" required /></label>
          <button className="primary" disabled={busy}>{busy ? '正在登录…' : '登录'}</button>
        </form>}
    </section>
  </main>

  const allowed = menu.filter(item => routes(access).includes(item.id))
  const [route, query] = hash.split('?')
  const current = allowed.find(item => route === '#/' + item.id) ?? allowed[0]
  const pages = allowed.map(({ id, title }) => ({ path: '/' + id, label: title, group: '平台管理' }))
  const tools = !access.mustChange && <QuickNav key={session.id} current={'/' + current.id} items={pages} />
  return <ViewState key={session.id}><div className="shell">
    <aside>
      {!access.mustChange && <NavDrawer current={'/' + current.id} items={pages} />}
      <Brand />
      {tools}
      <nav aria-label="平台管理">{allowed.map(({ id, title, icon: Icon }) =>
        <Fragment key={id}>
          {id === 'overview' && <small>数据中心</small>}
          {id === 'shops' && <small>业务管理</small>}
          {id === 'applications' && <small>外卖运营</small>}
          {id === 'audit' && <small>系统管理</small>}
          <a href={'#/' + id} aria-current={current.id === id ? 'page' : undefined}>
            <Icon size={18} />{title}
          </a>
        </Fragment>)}</nav>
      <div className="account"><strong>{session.userName}</strong>平台管理员
        <button onClick={() => logout('')}><LogOut size={16} />退出登录</button>
      </div>
    </aside>
    <main>
      <header className="life-entry-head"><div><small>平台管理</small><h1>{current.title}</h1></div><ThemePicker /></header>
      <Suspense fallback={<p role="status">{analysis.some(item => item.id === current.id) ? '正在加载数据中心…' : '正在加载…'}</p>}>
        {analysis.some(item => item.id === current.id)
          ? <Analytics section={current.id} voucher={query === 'voucher'} />
          : current.id === 'appeals' || current.id === 'performance' || current.id === 'audit'
          ? <Business section={current.id} />
          : current.id === 'password'
          ? <Password session={session} required={!!access.mustChange} done={() => logout('密码已更新，请重新登录')} />
          : current.id === 'categories' ? <Categories />
          : current.id === 'regions' ? <Regions />
          : current.id === 'vouchers' ? <Vouchers key={hash} compensation={query === 'compensation'} />
          : current.id === 'reports' ? <Reports key={hash} author={new URLSearchParams(query).get('author') || ''} />
          : current.id === 'users' ? <ReviewUsers />
          : current.id === 'submissions' ? <Moderation key={hash} kind="shops" reported={false} />
          : current.id === 'blogs' || current.id === 'comments' ? <Moderation key={hash} kind={current.id}
            reported={current.id === 'comments' && query === 'reported'} />
          : <Directory key={current.id} resource={current.id === 'shops' ? 'shops' : 'applications'} />}
      </Suspense>
    </main>
  </div></ViewState>
}

function Password({ session, required, done }: { session: Session; required: boolean; done: () => void }) {
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  async function change(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const newPassword = data.get('newPassword')
    if (newPassword !== data.get('confirm')) return setError('两次输入的新密码不一致')
    setBusy(true)
    try {
      await api({ path: '/employee/editPassword', method: 'PUT', body: {
        empId: session.id, oldPassword: data.get('oldPassword'), newPassword,
      } })
      done()
    } catch (failure) {
      setError(message(failure))
    } finally {
      setBusy(false)
    }
  }
  return <form className="password" onSubmit={change}>
    {required && <strong>请先完成改密，再进入管理端。</strong>}
    <label>当前密码<input type="password" name="oldPassword" autoComplete="current-password" required /></label>
    <label>新密码<input type="password" name="newPassword" autoComplete="new-password" minLength={6} required />
      <small>至少 6 位，包含大小写字母、数字和特殊字符。</small></label>
    <label>确认新密码<input type="password" name="confirm" autoComplete="new-password" required /></label>
    {error && <p className="life-error" role="alert">{error}</p>}
    <button className="primary" disabled={busy}>保存并重新登录</button>
  </form>
}

createRoot(document.getElementById('root')!).render(<App />)
