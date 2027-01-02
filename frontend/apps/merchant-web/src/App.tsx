import { lazy, Suspense, useEffect, useState, useSyncExternalStore } from 'react'
import { History, ChevronDown, KeyRound, LogOut, Store, X } from 'lucide-react'
import { api, expanded, errorMessage, readSession, saveSession } from './api'
import type { EmployeeAccess } from './api'
import { expiredEvent, logoutMerchant, merchantKey, type StoreSession } from './pages/registration/merchantApi'
import { ThemePicker, QuickNav, NavDrawer, ViewState } from '@life/admin-ui'
import { orderStatus } from '@life/shared-types'
import { changes } from './changes'
import { Confirm, ErrorNotice, Modal, Status, useOperation, useResource } from './components/common/ui'
import { orderSource } from './pages/order/order-links'
import { Brand } from './components/common/Brand'
import { Login } from './pages/auth/LoginPage'
import { useOrderSocket } from './hooks/useOrderSocket'
import {
  editorRoutes, hasPermission, locationPath, nav, navGroups, navItem,
  replaceRoute, subscribeLocation, type CurrentAccess,
} from './router/navigation'

// 业务路由与开店表单按需加载，缩小首屏主包体积。
const MerchantPortal = lazy(() => import('./pages/registration/MerchantPortal'))
const Dispatch = lazy(() => import('./pages/dispatch/DispatchPage').then(m => ({ default: m.Dispatch })))
const Refunds = lazy(() => import('./pages/refund/RefundsPage'))
const Campaigns = lazy(() => import('./pages/marketing/CampaignsPage'))
const StoreSettings = lazy(() => import('./pages/merchant/StoreSettingsPage'))
const Dashboard = lazy(() => import('./pages/dashboard/DashboardPage'))
const Employees = lazy(() => import('./pages/employee/EmployeesPage').then(m => ({ default: m.Employees })))
const EmployeeEditor = lazy(() => import('./pages/employee/EmployeesPage').then(m => ({ default: m.EmployeeEditor })))
const PasswordEditor = lazy(() => import('./pages/employee/EmployeesPage').then(m => ({ default: m.PasswordEditor })))
const Categories = lazy(() => import('./pages/category/CategoriesPage'))
const Catalog = lazy(() => import('./pages/catalog/CatalogPage').then(m => ({ default: m.Catalog })))
const ProductEditor = lazy(() => import('./pages/catalog/CatalogPage').then(m => ({ default: m.ProductEditor })))
const OrderReviews = lazy(() => import('./pages/order/OrderReviewsPage'))
const Orders = lazy(() => import('./pages/order/OrdersPage').then(m => ({ default: m.Orders })))
const VoucherOrders = lazy(() => import('./pages/VoucherOrders'))
const Reports = lazy(() => import('./pages/report/ReportsPage'))
const Audit = lazy(() => import('./pages/audit/AuditPage'))
const Notifications = lazy(() => import('./pages/notification/NotificationsPage'))

const loadMerchant = (signal: AbortSignal) => api<{ name: string }>('/merchant/current', { signal })
const loadStore = (signal: AbortSignal) => api<number>('/shop/status', { signal })

export default function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem(merchantKey))
  const [session, setSession] = useState<StoreSession | null>(readSession)
  const [expired, setExpired] = useState(false)
  const location = useSyncExternalStore(subscribeLocation, locationPath)
  const [path, search] = location.split('?')
  const center = path === '/register' || path === '/merchant'
  const staff = path === '/login' || !!navItem(path)

  function clearStore() {
    saveSession(null)
    setSession(null)
  }

  useEffect(() => {
    // 经营凭证过期时商家可从中心重试，商家身份失效时同步清理关联的经营凭证。
    function expireStore() {
      setSession(null)
      setExpired(true)
      replaceRoute(sessionStorage.getItem(merchantKey) ? '/merchant' : '/login')
    }
    function expireMerchant() {
      clearStore()
      setToken(null)
      setExpired(true)
      replaceRoute('/merchant')
    }
    window.addEventListener('ease2k-session-expired', expireStore)
    window.addEventListener(expiredEvent, expireMerchant)
    return () => {
      window.removeEventListener('ease2k-session-expired', expireStore)
      window.removeEventListener(expiredEvent, expireMerchant)
    }
  }, [])

  useEffect(() => {
    // 返回中心后丢弃旧经营令牌，下次进入时重新核对平台审批和岗位状态。
    if (session?.linked && (center || !token)) clearStore()
  }, [session, center, token])

  function loginMerchant(value: string) {
    clearStore()
    sessionStorage.setItem(merchantKey, value)
    setToken(value)
    setExpired(false)
    replaceRoute('/merchant')
  }

  function loginStore(value: StoreSession) {
    saveSession(value)
    setExpired(false)
    setSession(value)
    if (value.linked) replaceRoute('/dashboard')
  }

  function logout() {
    clearStore()
    logoutMerchant()
    setToken(null)
    setExpired(false)
    replaceRoute(token || center || session?.linked ? '/merchant' : '/login')
  }

  if (token && (center || !session?.linked)) {
    return <Suspense fallback={<p className="service-note" role="status">正在打开商家中心…</p>}>
      <MerchantPortal token={token} logout={logout} enter={loginStore} />
    </Suspense>
  }
  // 同一标签页只能操作一个身份。旧店长、员工需先明确退出，避免新商家误入原门店。
  if (session && !session.linked && center) return <main className="main-content">
    <section className="panel not-found">
      <p>当前已登录门店账号。请先退出，再使用商家账号。</p>
      <button className="button primary" onClick={logout}>退出并切换账号</button>
      <a href="#/login">返回门店</a>
    </section>
  </main>
  if (!session || (session.linked && !token)) {
    if (staff && !session?.linked) return <Login key="staff" onLogin={loginStore} expired={expired} />
    return <Login key={path} register={path === '/register'} onMerchant={loginMerchant} expired={expired} />
  }
  return <SignedIn key={session.token} session={session} path={path} search={search} onLogout={logout} />
}

// 登录后读取最新权限，据此筛选导航并限制路由访问。
function SignedIn({ session, path, search, onLogout }: {
  session: StoreSession; path: string; search: string; onLogout: () => void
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
        if (!pending.signal.aborted) {
          setAccess({ ...current, permissions: expanded(current.permissions) })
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
    if (!access || access.role === 'PLATFORM' || !entry) return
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
  // 角色按服务端返回值核定，平台账号不会挂载门店工作区或触发门店接口。
  if (access.role === 'PLATFORM' || (session.linked && access.mustChange)) return <main className="main-content">
    <section className="panel not-found">
      <p>{access.role === 'PLATFORM' ? '请在平台管理后台使用平台账号登录。' : '商家经营权限需要重新核验，请联系平台。'}</p>
      <button className="button primary" onClick={onLogout}>退出登录</button>
    </section>
  </main>
  // 首次登录只挂载改密表单，关闭弹窗即退出受限会话。
  if (access.mustChange) return <Suspense fallback={<p role="status">正在加载…</p>}>
    <PasswordEditor requiredChange id={session.id} onClose={onLogout} onDone={onLogout} />
  </Suspense>
  if (entry) return null
  return <Admin session={session} access={access} home={home} path={path} search={search} onLogout={onLogout} />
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
  session: StoreSession; access: CurrentAccess; home: string; path: string; search: string; onLogout: () => void
}) {
  const [dialog, setDialog] = useState<'password' | 'store' | 'changes'>()
  const logout = useOperation()
  const role = session.linked ? '商家' : access.admin ? '店长' : '员工'
  const shop = useResource<number | undefined>(loadStore)
  const merchant = useResource<{ name: string } | undefined>(loadMerchant)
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

  const pages = visibleNav.flatMap(group => group.items.map(({ path, label }) => ({ path, label, group: group.label })))
  // 新增页面同时要求可见和可编辑，搜索不增加原路由以外的权限。
  const shortcuts = pages.flatMap(({ path }) => {
    if (path === '/order') return [{ path: path + '?status=' + orderStatus.pending, label: '查看待接单', group: '快捷操作' }]
    if (path === '/employee' || (canEdit && (path === '/dish' || path === '/setmeal'))) {
      const name = path === '/employee' ? '员工' : path === '/dish' ? '菜品' : '套餐'
      return [{ path: path + '/add', label: '新增' + name, group: '快捷操作' }]
    }
    return []
  })

  function signOut() {
    // 独立商家的注销接口会同时吊销经营凭证，避免被员工注销请求阻塞。
    if (session.linked) return onLogout()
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
        : home === '/account' ? '当前账号暂无门店管理权限。配送任务请在骑手端处理。' : '请从导航选择要使用的功能。'}</p></div>
      case '/audit': return <Audit platform={false} />
      case '/dashboard': return <Dashboard name={userName} canStock={canStock} canManageOrders={canManageOrders}
        canManageCatalog={hasPermission(access, 'CATALOG_VIEW')} canViewReports={hasPermission(access, 'REPORTS')} admin={access.admin} />
      case '/dispatch': return <Dispatch />
      case '/refunds': return <Refunds platform={false} />
      case '/campaigns': return <Campaigns />
      case '/voucher-orders': return <VoucherOrders />
      case '/reviews': return <OrderReviews canReply={hasPermission(access, 'ORDER_PROCESS')} />
      case '/order': return <Orders source={orderSource(params, pages)} process={hasPermission(access, 'ORDER_PROCESS')} cancel={hasPermission(access, 'ORDER_CANCEL')} key={search} initialStatus={params.get('status') ?? ''} initialOrderId={params.get('orderId') ?? undefined} />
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
      <aside className="sidebar">
        <a href={`#${home}`}><Brand /></a>
        <nav id="admin-nav" aria-label="管理端导航">
          {session.linked && <a href="#/merchant"><Store size={19} aria-hidden="true" />商家中心</a>}
          {visibleNav.map(({ label, items }) => (
            <div className="nav-group" key={label}>
              <p>{label}</p>
              {items.map(({ path: link, label: itemLabel, icon: Icon }) => (
                <a key={link} href={`#${link}`} aria-current={base === link ? 'page' : undefined}>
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
            <NavDrawer current={base} items={pages} />
            <h1>{merchant.data && <span className="shop-title">{merchant.data.name} · </span>}{title}</h1>
          </div>
          <div className="topbar-tools">
            {!!pages.length && <QuickNav current={path} items={[...pages, ...shortcuts]} />}
            {shop.data != null && (canChangeShop
              ? <button type="button" className="store-button" onClick={() => setDialog('store')}><Status active={shop.data === 1}>{shop.data === 1 ? '营业中' : '已打烊'}</Status></button>
              : <Status active={shop.data === 1}>{shop.data === 1 ? '营业中' : '已打烊'}</Status>)}
            <button type="button" className="text-button changes-trigger" aria-label="更新日志" title="更新日志" aria-haspopup="dialog" onClick={() => setDialog('changes')}>
              <History size={17} aria-hidden="true" /><span>更新日志</span>
            </button>
            <ThemePicker />
            <details className="account">
              <summary aria-label={session.linked ? '商家账号菜单' : '员工账号菜单'}><span className="account-name">{role} · {userName}</span><span className="avatar" aria-hidden="true">{userName?.charAt(0).toUpperCase() || '员'}</span><ChevronDown size={15} aria-hidden="true" /></summary>
              <div className="account-menu">
                {/* 窄屏把低频日志移入账号菜单，保留营业状态和快捷导航。 */}
                <button type="button" className="text-button account-changes" onClick={event => {
                  event.currentTarget.closest('details')!.open = false
                  setDialog('changes')
                }}><History size={16} />更新日志</button>
                {session.linked
                  ? <button type="button" className="text-button" onClick={() => replaceRoute('/merchant')}><Store size={16} />商家中心</button>
                  : <button type="button" className="text-button" onClick={(event) => { event.currentTarget.closest('details')!.open = false; setDialog('password') }}><KeyRound size={16} />修改密码</button>}
                <button type="button" className="text-button" onClick={signOut} disabled={logout.busy}><LogOut size={16} />{logout.busy ? '正在退出…' : '退出登录'}</button>
              </div>
            </details>
          </div>
        </header>
        <main className="main-content"><ViewState><Suspense fallback={<p role="status">正在加载页面…</p>}>{page()}</Suspense></ViewState></main>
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
      {!session.linked && dialog === 'password' && <Suspense fallback={null}><PasswordEditor id={session.id} onClose={() => setDialog(undefined)} onDone={signOut} /></Suspense>}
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
