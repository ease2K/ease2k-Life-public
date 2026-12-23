import { useEffect, useState, useSyncExternalStore } from 'react'
import type { FormEvent } from 'react'
import { ArrowRight, Bell, Ticket, MessageSquare, Boxes, ChevronDown, ClipboardList, CookingPot, Eye, EyeOff, History, House, KeyRound, LogOut, Menu, Package, TrendingUp, Users, X } from 'lucide-react'
import { api, expanded, errorMessage, readSession, saveSession } from './api'
import type { EmployeeAccess, EmployeePermission, Id, Session } from './api'
import { changes } from './changes'
import { Confirm, ErrorNotice, Field, Modal, Status, useOperation, useResource } from './ui'
import { Dispatch, RiderDesk } from './pages/Dispatch'
import Refunds from './pages/Refunds'
import Campaigns from './pages/Campaigns'
import StoreSettings from './pages/StoreSettings'
import Dashboard from './pages/Dashboard'
import { Employees, EmployeeEditor, PasswordEditor } from './pages/Employees'
import Categories from './pages/Categories'
import { Catalog, ProductEditor } from './pages/Catalog'
import OrderReviews from './pages/OrderReviews'
import { Orders } from './pages/Orders'
import PlatformPerformance from './pages/Performance'
import Reports from './pages/Reports'
import Audit from './pages/Audit'
import Applications from './pages/Applications'
import PlatformShops from './pages/PlatformShops'
import Notifications from './pages/Notifications'
import newOrderSound from './assets/new-order.mp3'
import orderReminderSound from './assets/order-reminder.mp3'

// 登录表单和登录响应的校验提示。
const loginUsernameRequired = '请输入管理账号。'
const loginTokenMissing = '登录接口未返回有效凭证。'

// 导航入口与后端权限代码对应，员工管理仅向店长开放。
type NavItem = { path: string; label: string; icon: typeof House; permission: EmployeePermission | 'RIDER' | 'ADMIN' | 'PLATFORM_SHOPS' | 'AUDIT' }

const navGroups: { label: string; items: NavItem[] }[] = [
  {
    label: '平台管理',
    items: [
      { path: '/shops', label: '商铺管理', icon: House, permission: 'PLATFORM_SHOPS' },
      { path: '/applications', label: '入驻审核', icon: ClipboardList, permission: 'PLATFORM_SHOPS' },
      { path: '/appeals', label: '售后申诉', icon: MessageSquare, permission: 'PLATFORM_SHOPS' },
      { path: '/performance', label: '经营看板', icon: TrendingUp, permission: 'PLATFORM_SHOPS' },
    ],
  },
  {
    label: '营业',
    items: [
      { path: '/dashboard', label: '工作台', icon: House, permission: 'DASHBOARD' },
      { path: '/order', label: '订单管理', icon: ClipboardList, permission: 'ORDER_VIEW' },
      { path: '/dispatch', label: '骑手与派单', icon: Package, permission: 'ADMIN' },
      { path: '/rider', label: '骑手工作台', icon: Package, permission: 'RIDER' },
      { path: '/campaigns', label: '营销活动', icon: Ticket, permission: 'ADMIN' },
      { path: '/refunds', label: '退款审核', icon: ClipboardList, permission: 'ADMIN' },
      { path: '/reviews', label: '订单评价', icon: MessageSquare, permission: 'ORDER_VIEW' },
    ],
  },
  {
    label: '菜单',
    items: [
      { path: '/category', label: '分类管理', icon: Boxes, permission: 'CATALOG_VIEW' },
      { path: '/dish', label: '菜品管理', icon: CookingPot, permission: 'CATALOG_VIEW' },
      { path: '/setmeal', label: '套餐管理', icon: Package, permission: 'CATALOG_VIEW' },
    ],
  },
  {
    label: '管理',
    items: [
      { path: '/statistics', label: '数据统计', icon: TrendingUp, permission: 'REPORTS' },
      { path: '/settings', label: '经营配置', icon: CookingPot, permission: 'ADMIN' },
      { path: '/employee', label: '员工管理', icon: Users, permission: 'ADMIN' },
      { path: '/audit', label: '操作日志', icon: History, permission: 'AUDIT' },
      { path: '/inform', label: '通知中心', icon: Bell, permission: 'ORDER_VIEW' },
    ],
  },
]
const nav = navGroups.flatMap(({ items }) => items)
const editorRoutes = ['/employee/add', '/dish/add', '/setmeal/add']
// 平台工作区没有当前门店，不能发起门店请求。
const skipStore = async () => undefined
const loadMerchant = (signal: AbortSignal) => api<{ name: string }>('/merchant/current', { signal })
const loadStore = (signal: AbortSignal) => api<number>('/shop/status', { signal })

type CurrentAccess = EmployeeAccess & { rider?: boolean }

function hasPermission(access: CurrentAccess, permission: NavItem['permission']) {
  // 平台角色没有门店业务权限，原内置管理员也不能使用平台接口。
  if (permission === 'RIDER') return access.rider === true
  if (permission === 'AUDIT') return access.admin || access.role === 'PLATFORM'
  if (permission === 'PLATFORM_SHOPS') return access.role === 'PLATFORM'
  if (access.role === 'PLATFORM') return false
  return access.admin || (permission !== 'ADMIN' && access.permissions.includes(permission))
}

function navItem(path: string) {
  const base = editorRoutes.includes(path) ? path.slice(0, -4) : path
  return nav.find((item) => item.path === base)
}

function locationPath() {
  return window.location.hash.startsWith('#/')
    ? window.location.hash.slice(1)
    : window.location.pathname + window.location.search
}

function subscribeLocation(update: () => void) {
  window.addEventListener('hashchange', update)
  window.addEventListener('popstate', update)
  return () => {
    window.removeEventListener('hashchange', update)
    window.removeEventListener('popstate', update)
  }
}

function replaceRoute(path: string) {
  window.history.replaceState(window.history.state, '', `/#${path}`)
  window.dispatchEvent(new Event('hashchange'))
}

export default function App() {
  const [session, setSession] = useState(readSession)
  const [expired, setExpired] = useState(false)
  const location = useSyncExternalStore(subscribeLocation, locationPath)
  const [path, search] = location.split('?')

  useEffect(() => {
    function expireSession() {
      setSession(null)
      setExpired(true)
    }
    window.addEventListener('ease2k-session-expired', expireSession)
    return () => window.removeEventListener('ease2k-session-expired', expireSession)
  }, [])

  useEffect(() => {
    if (!session && path !== '/login') {
      replaceRoute(navItem(path) ? `/login?redirect=${encodeURIComponent(location)}` : '/login')
    }
  }, [session, location, path])

  function login(value: Session) {
    saveSession(value)
    setExpired(false)
    setSession(value)
  }

  function logout() {
    saveSession(null)
    setExpired(false)
    setSession(null)
    replaceRoute('/login')
  }

  if (!session) return <Login onLogin={login} expired={expired} />
  return <SignedIn key={session.token} session={session} path={path} search={search ?? ''} onLogout={logout} />
}

// 登录后读取最新权限，据此筛选导航并限制路由访问。
function SignedIn({ session, path, search, onLogout }: {
  session: Session; path: string; search: string; onLogout: () => void
}) {
  const [access, setAccess] = useState<CurrentAccess>()
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let request: AbortController | undefined

    async function refresh() {
      request?.abort()
      const pending = new AbortController()
      request = pending
      try {
        const current = await api<EmployeeAccess>('/employee/me', { signal: pending.signal })
        // 骑手资格不授予订单管理权限。独立单店没有该接口时保留员工原有导航。
        const rider = current.role === 'STAFF' && !current.mustChange &&
          await api<{ profile?: unknown }>('/dispatch/mine?summary=true', { signal: pending.signal })
            .then(data => !!data.profile).catch(() => false)
        if (!pending.signal.aborted) {
          setAccess({ ...current, rider, permissions: expanded(current.permissions) })
          setError('')
        }
      } catch (error) {
        if (!pending.signal.aborted) {
          setAccess(undefined)
          setError(errorMessage(error))
        }
      }
    }

    void refresh()
    window.addEventListener('focus', refresh)
    // 空闲页面也会感知强制下线，后台标签页重新聚焦时再刷新。
    const timer = window.setInterval(() => { if (!document.hidden) void refresh() }, 30000)
    window.addEventListener('ease2k-access-changed', refresh)
    return () => {
      request?.abort()
      window.removeEventListener('focus', refresh)
      window.clearInterval(timer)
      window.removeEventListener('ease2k-access-changed', refresh)
    }
  }, [attempt])

  const home = access ? nav.find((item) => hasPermission(access, item.permission))?.path ?? '/account' : '/account'
  const entry = path === '/' || path === '/login'

  useEffect(() => {
    if (!access || !entry) return
    const redirect = new URLSearchParams(search).get('redirect')
    const item = redirect ? navItem(redirect.split('?')[0]) : undefined
    replaceRoute(item && redirect && hasPermission(access, item.permission) ? redirect : home)
  }, [access, entry, home, search])

  if (!access) return <main className="main-content">
    {error ? <>
      <ErrorNotice message={error} retry={() => { setError(''); setAttempt((value) => value + 1) }} />
      <button className="text-button" onClick={onLogout}>退出登录</button>
    </> : <p role="status">正在加载账号权限…</p>}
  </main>
  // 首次登录只挂载改密表单，关闭弹窗即退出受限会话。
  if (access.mustChange) return <PasswordEditor requiredChange id={session.id} onClose={onLogout} onDone={onLogout} />
  if (entry) return null
  return <Admin session={session} access={access} home={home} path={path} search={search} onLogout={onLogout} />
}

// 与 Review 共用原始透明标志，旁边的字标提供可读名称。
function Brand() {
  return <div className="brand"><img src="/favicon.svg" alt="" /><strong>ease2k</strong> Life</div>
}

function Login({ onLogin, expired }: { onLogin: (value: Session) => void; expired: boolean }) {
  const [showPassword, setShowPassword] = useState(false)
  const operation = useOperation()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    void operation.run(async () => {
      const username = String(values.get('username')).trim()
      const password = String(values.get('password'))
      if (!username) throw new Error(loginUsernameRequired)
      const session = await api<Session>('/employee/login', { method: 'POST', body: { username, password } })
      if (!session?.token) throw new Error(loginTokenMissing)
      onLogin(session)
    })
  }

  return (
    <main className="login">
      <div className="login-cover">
        <Brand />
        <div className="login-cover-copy"><h2>统一管理后台</h2><p>管理商铺服务、门店经营与员工权限。</p></div>
      </div>
      <div className="login-body">
        <form className="login-form" onSubmit={submit}>
          <div><h1>管理后台登录</h1><p>使用平台、店长或员工账号登录。</p></div>
          <fieldset disabled={operation.busy}>
            <Field label="管理账号"><input name="username" autoComplete="username" placeholder="输入管理账号" required /></Field>
            <Field label="密码" controlId="login-password"><span className="password-field">
              <input id="login-password" name="password" autoComplete="current-password" type={showPassword ? 'text' : 'password'} placeholder="输入密码" required />
              <button className="icon-button" type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? '隐藏密码' : '显示密码'}>{showPassword ? <EyeOff size={18} /> : <Eye size={18} />}</button>
            </span></Field>
          </fieldset>
          <ErrorNotice message={operation.error || (expired ? '登录已过期，请重新登录。' : '')} />
          <button className="button primary login-submit" disabled={operation.busy}>{operation.busy ? '正在登录…' : '登录'}<ArrowRight size={18} /></button>
        </form>
      </div>
    </main>
  )
}

type LiveNotice = { orderId?: Id; type: number; content: string }

function useOrderSocket(token: string) {
  const [notice, setNotice] = useState<LiveNotice>()
  useEffect(() => {
    let socket: WebSocket | undefined
    let timer: number | undefined
    let retryDelay = 1000
    let stopped = false

    function connect() {
      const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
      const connection = new WebSocket(`${protocol}//${window.location.host}/ws/orders`)
      socket = connection
      connection.onopen = () => {
        retryDelay = 1000
        connection.send(token)
      }
      connection.onmessage = ({ data }) => {
        if (stopped) return
        try {
          const value = JSON.parse(data)
          if ([1, 2].includes(value?.type) && typeof value.content === 'string') {
            setNotice(value)
            const sound = new Audio(value.type === 1 ? newOrderSound : orderReminderSound)
            void sound.play().catch(() => {})
          }
        } catch {
          // 忽略格式无效的通知。
        }
      }
      connection.onclose = ({ code }) => {
        if (stopped || code === 1008) return
        timer = window.setTimeout(connect, retryDelay)
        retryDelay = Math.min(retryDelay * 2, 30000)
      }
    }

    timer = window.setTimeout(connect, 0)
    return () => {
      stopped = true
      window.clearTimeout(timer)
      socket?.close()
    }
  }, [token])
  return { notice, dismiss: () => setNotice(undefined) }
}

function OrderAlerts({ token }: { token: string }) {
  const { notice, dismiss } = useOrderSocket(token)
  if (!notice) return null
  return <aside className="live-notice" role="status">
    <div className="section-heading"><strong>{notice.type === 1 ? '有新订单' : '客户催单'}</strong><button className="icon-button" type="button" aria-label="关闭通知" onClick={dismiss}><X size={17} /></button></div>
    <p>{notice.content}</p>
    <a href={notice.orderId ? `#/order?orderId=${encodeURIComponent(notice.orderId)}` : '#/order?status=2'} onClick={dismiss}>查看订单</a>
  </aside>
}

function Admin({ session, access, home, path, search, onLogout }: {
  session: Session; access: CurrentAccess; home: string; path: string; search: string; onLogout: () => void
}) {
  const [menuOpen, setMenuOpen] = useState(false)
  const [dialog, setDialog] = useState<'password' | 'store' | 'changes'>()
  const logout = useOperation()
  const platform = access.role === 'PLATFORM'
  const role = platform ? '平台管理员' : access.admin ? '店长' : '员工'
  const shop = useResource<number | undefined>(platform ? skipStore : loadStore)
  const merchant = useResource<{ name: string } | undefined>(platform ? skipStore : loadMerchant)
  const canEdit = hasPermission(access, 'CATALOG_EDIT')
  const canStock = hasPermission(access, 'STOCK_EDIT')
  const canManageOrders = hasPermission(access, 'ORDER_VIEW')
  const canChangeShop = hasPermission(access, 'SHOP_STATUS')
  const userName = session.name || session.userName
  const params = new URLSearchParams(search)
  const id = params.get('id') ?? undefined
  const base = '/' + path.split('/')[1]
  const item = navItem(path)
  const title = editorRoutes.includes(path)
    ? `${id ? '编辑' : '新增'}${{ '/employee': '员工', '/dish': '菜品', '/setmeal': '套餐' }[base]}`
    : item?.label ?? (path === '/account' ? '账号' : '页面未找到')
  const visibleNav = navGroups
    .map(({ label, items }) => ({ label, items: items.filter(({ permission }) => hasPermission(access, permission)) }))
    .filter(({ items }) => items.length > 0)

  function signOut() {
    void logout.run(async () => {
      try {
        await api('/employee/logout', { method: 'POST' })
      } finally {
        onLogout()
      }
    })
  }

  function page() {
    if ((item && !hasPermission(access, item.permission)) || (['/dish/add', '/setmeal/add'].includes(path) && !canEdit)) {
      return <div className="panel not-found"><p>当前账号没有访问此页面的权限。</p><a href={`#${home}`} className="button primary">返回首页</a></div>
    }
    switch (path) {
      case '/account': return <div className="panel not-found"><p>{canChangeShop && home === '/account'
        ? '可在页面顶部切换店铺营业状态。'
        : home === '/account' ? '当前账号暂无业务权限，请联系管理员。' : '请从导航选择要使用的功能。'}</p></div>
      case '/audit': return <Audit platform={platform} />
      case '/performance': return <PlatformPerformance />
      case '/applications': return <Applications />
      case '/shops': return <PlatformShops />
      case '/dashboard': return <Dashboard name={userName} canManageOrders={canManageOrders}
        canManageCatalog={hasPermission(access, 'CATALOG_VIEW')} canViewReports={hasPermission(access, 'REPORTS')} admin={access.admin} />
      case '/appeals': return <Refunds platform />
      case '/dispatch': return <Dispatch />
      case '/rider': return <RiderDesk />
      case '/refunds': return <Refunds platform={false} />
      case '/campaigns': return <Campaigns />
      case '/reviews': return <OrderReviews canReply={hasPermission(access, 'ORDER_PROCESS')} />
      case '/order': return <Orders process={hasPermission(access, 'ORDER_PROCESS')} cancel={hasPermission(access, 'ORDER_CANCEL')} key={search} initialStatus={params.get('status') ?? ''} initialOrderId={params.get('orderId') ?? undefined} />
      case '/category': return <Categories canEdit={canEdit} />
      case '/dish': return <Catalog canEdit={canEdit} canStock={canStock} key="dish" kind="dish" />
      case '/setmeal': return <Catalog canEdit={canEdit} canStock={canStock} key="setmeal" kind="setmeal" />
      case '/dish/add': return <ProductEditor key={`dish:${id ?? ''}`} kind="dish" id={id} />
      case '/setmeal/add': return <ProductEditor key={`setmeal:${id ?? ''}`} kind="setmeal" id={id} />
      case '/statistics': return <Reports />
      case '/settings': return <StoreSettings />
      case '/employee': return <Employees managerId={session.id} />
      case '/employee/add': return <EmployeeEditor key={id ?? 'new'} id={id} />
      case '/inform': return <Notifications />
      default: return <div className="panel not-found"><p>此页面不存在。</p><a href={`#${home}`} className="button primary">返回首页</a></div>
    }
  }

  return (
    <div className="admin">
      <aside className={`sidebar ${menuOpen ? 'is-open' : ''}`}>
        <a href={`#${home}`} onClick={() => setMenuOpen(false)}><Brand /></a>
        <nav id="admin-nav" aria-label="管理端导航">
          {visibleNav.map(({ label, items }) => (
            <div className="nav-group" key={label}>
              <p>{label}</p>
              {items.map(({ path: link, label: itemLabel, icon: Icon }) => (
                <a key={link} href={`#${link}`} aria-current={base === link ? 'page' : undefined} onClick={() => setMenuOpen(false)}>
                  <Icon size={19} aria-hidden="true" />{itemLabel}
                </a>
              ))}
            </div>
          ))}
        </nav>
      </aside>
      <div className="admin-main">
        <header className="topbar">
          <div className="topbar-title">
            <button className="icon-button menu-button" type="button" aria-label={menuOpen ? '关闭导航' : '打开导航'} aria-expanded={menuOpen} aria-controls="admin-nav" onClick={() => setMenuOpen(!menuOpen)}>{menuOpen ? <X size={21} /> : <Menu size={21} />}</button>
            <h1>{merchant.data && merchant.data.name + ' · '}{title}</h1>
          </div>
          <div className="topbar-tools">
            {shop.data != null && (canChangeShop
              ? <button type="button" className="store-button" onClick={() => setDialog('store')}><Status active={shop.data === 1}>{shop.data === 1 ? '营业开关已开' : '已打烊'}</Status></button>
              : <Status active={shop.data === 1}>{shop.data === 1 ? '营业开关已开' : '已打烊'}</Status>)}
            <button type="button" className="text-button changes-trigger" aria-label="更新日志" title="更新日志" aria-haspopup="dialog" onClick={() => setDialog('changes')}>
              <History size={17} aria-hidden="true" /><span>更新日志</span>
            </button>
            <details className="account">
              <summary aria-label="员工账号菜单"><span className="account-name">{role} · {userName}</span><span className="avatar" aria-hidden="true">{userName?.charAt(0).toUpperCase() || '员'}</span><ChevronDown size={15} aria-hidden="true" /></summary>
              <div className="account-menu">
                <button type="button" className="text-button" onClick={(event) => { event.currentTarget.closest('details')!.open = false; setDialog('password') }}><KeyRound size={16} />修改密码</button>
                <button type="button" className="text-button" onClick={signOut} disabled={logout.busy}><LogOut size={16} />{logout.busy ? '正在退出…' : '退出登录'}</button>
              </div>
            </details>
          </div>
        </header>
        <main className="main-content">{page()}</main>
      </div>
      {/* 日志随管理端构建，查看时保留当前业务页和筛选条件。 */}
      {dialog === 'changes' && (
        <Modal title="更新日志" onClose={() => setDialog(undefined)}>
          <div className="changes-feed" tabIndex={0} aria-label="管理端更新记录" role="region">
            {changes.map(({ date, items }) => (
              <section className="changes-day" key={date}>
                <h3><time dateTime={date}>{date}</time></h3>
                {items.map(({ kind, tone, text }) => (
                  <div className="changes-row" key={text}>
                    <span className={`changes-tag ${tone}`}>{kind}</span>{text}
                  </div>
                ))}
              </section>
            ))}
          </div>
        </Modal>
      )}
      {dialog === 'password' && <PasswordEditor id={session.id} onClose={() => setDialog(undefined)} onDone={signOut} />}
      {dialog === 'store' && canChangeShop && <Confirm
        title={shop.data === 1 ? '设置打烊' : '开始营业'}
        detail={shop.data === 1 ? '确认将店铺切换为打烊状态？' : '确认开启营业开关？仅在配置的营业时段内接单。'}
        action={() => api(`/shop/${shop.data === 1 ? 0 : 1}`, { method: 'PUT' })}
        onClose={() => setDialog(undefined)}
        onDone={() => { setDialog(undefined); shop.reload() }}
      />}
      {canManageOrders && <OrderAlerts token={session.token} />}
    </div>
  )
}
