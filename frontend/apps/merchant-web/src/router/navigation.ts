import { Bell, Boxes, ClipboardList, CookingPot, History, House, MessageSquare, Package, Ticket, TrendingUp, Users } from 'lucide-react'
import type { EmployeeAccess, EmployeePermission } from '../api'

// 展示入口与路由使用相同的权限判断，实际访问仍由后端校验。
type NavItem = { path: string; label: string; icon: typeof House; permission: EmployeePermission | 'RIDER' | 'ADMIN' | 'PLATFORM_SHOPS' | 'AUDIT' }

export const navGroups: { label: string; items: NavItem[] }[] = [
  {
    label: '外卖平台管理',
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
      { path: '/voucher-orders', label: '到店券管理', icon: Ticket, permission: 'VOUCHER_VERIFY' },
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
export const nav = navGroups.flatMap(({ items }) => items)
export const editorRoutes = ['/employee/add', '/dish/add', '/setmeal/add']

export type CurrentAccess = EmployeeAccess & { rider?: boolean }

export function hasPermission(access: CurrentAccess, permission: NavItem['permission']) {
  // 平台角色没有门店业务权限，原内置管理员也不能使用平台接口。
  if (permission === 'RIDER') return access.rider === true
  if (permission === 'AUDIT') return access.admin || access.role === 'PLATFORM'
  if (permission === 'PLATFORM_SHOPS') return access.role === 'PLATFORM'
  if (access.role === 'PLATFORM') return false
  return access.admin || (permission !== 'ADMIN' && access.permissions.includes(permission))
}

export function navItem(path: string) {
  const base = editorRoutes.includes(path) ? path.slice(0, -4) : path
  return nav.find((item) => item.path === base)
}

export function locationPath() {
  return window.location.hash.startsWith('#/')
    ? window.location.hash.slice(1)
    : window.location.pathname + window.location.search
}

export function subscribeLocation(update: () => void) {
  window.addEventListener('hashchange', update)
  window.addEventListener('popstate', update)
  return () => {
    window.removeEventListener('hashchange', update)
    window.removeEventListener('popstate', update)
  }
}

export function replaceRoute(path: string) {
  window.history.replaceState(window.history.state, '', `/#${path}`)
  window.dispatchEvent(new Event('hashchange'))
}
