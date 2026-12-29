import { useEffect, useState, useSyncExternalStore } from 'react'
import { History, ChevronDown, KeyRound, LogOut, X } from 'lucide-react'
import { api, expanded, errorMessage, readSession, saveSession } from './api'
import type { EmployeeAccess, Session } from './api'
import { ThemePicker, QuickNav, NavDrawer, ViewState } from '@life/admin-ui'
import { orderStatus } from '@life/shared-types'
import { changes } from './changes'
import { Confirm, ErrorNotice, Modal, Status, useOperation, useResource } from './components/common/ui'
import { Dispatch, RiderDesk } from './pages/dispatch/DispatchPage'
import Refunds from './pages/refund/RefundsPage'
import Campaigns from './pages/marketing/CampaignsPage'
import StoreSettings from './pages/merchant/StoreSettingsPage'
import Dashboard from './pages/dashboard/DashboardPage'
import { Employees, EmployeeEditor, PasswordEditor } from './pages/employee/EmployeesPage'
import Categories from './pages/category/CategoriesPage'
import { Catalog, ProductEditor } from './pages/catalog/CatalogPage'
import { orderSource } from './pages/order/order-links'
import OrderReviews from './pages/order/OrderReviewsPage'
import { Orders } from './pages/order/OrdersPage'
import PlatformPerformance from './pages/platform/PerformancePage'
import VoucherOrders from './pages/VoucherOrders'
import Reports from './pages/report/ReportsPage'
import Audit from './pages/audit/AuditPage'
import Applications from './pages/platform/ApplicationsPage'
import PlatformShops from './pages/platform/PlatformShopsPage'
import Notifications from './pages/notification/NotificationsPage'
import { Brand } from './components/common/Brand'
import { Login } from './pages/auth/LoginPage'
import { useOrderSocket } from './hooks/useOrderSocket'
import {
  editorRoutes, hasPermission, locationPath, nav, navGroups, navItem,
  replaceRoute, subscribeLocation, type CurrentAccess,
} from './router/navigation'

// 平台工作区没有当前门店，不能发起门店请求。
const skipStore = async () => undefined
const loadMerchant = (signal: AbortSignal) => api<{ name: string }>('/merchant/current', { signal })
const loadStore = (signal: AbortSignal) => api<number>('/shop/status', { signal })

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
      case '/dashboard': return <Dashboard name={userName} canStock={canStock} canManageOrders={canManageOrders}
        canManageCatalog={hasPermission(access, 'CATALOG_VIEW')} canViewReports={hasPermission(access, 'REPORTS')} admin={access.admin} />
      case '/appeals': return <Refunds platform />
      case '/dispatch': return <Dispatch />
      case '/rider': return <RiderDesk />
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
              <summary aria-label="员工账号菜单"><span className="account-name">{role} · {userName}</span><span className="avatar" aria-hidden="true">{userName?.charAt(0).toUpperCase() || '员'}</span><ChevronDown size={15} aria-hidden="true" /></summary>
              <div className="account-menu">
                {/* 窄屏把低频日志移入账号菜单，保留营业状态和快捷导航。 */}
                <button type="button" className="text-button account-changes" onClick={event => {
                  event.currentTarget.closest('details')!.open = false
                  setDialog('changes')
                }}><History size={16} />更新日志</button>
                <button type="button" className="text-button" onClick={(event) => { event.currentTarget.closest('details')!.open = false; setDialog('password') }}><KeyRound size={16} />修改密码</button>
                <button type="button" className="text-button" onClick={signOut} disabled={logout.busy}><LogOut size={16} />{logout.busy ? '正在退出…' : '退出登录'}</button>
              </div>
            </details>
          </div>
        </header>
        <main className="main-content"><ViewState>{page()}</ViewState></main>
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
