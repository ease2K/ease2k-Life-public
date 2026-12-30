import { Bell, Boxes, ClipboardList, CookingPot, History, House, MessageSquare, Package, Ticket, TrendingUp, Users } from 'lucide-react'
import type { EmployeeAccess, EmployeePermission } from '../api'

// 展示入口与路由使用相同的权限判断，实际访问仍由后端校验。
type NavItem = { path: string; label: string; icon: typeof House; permission: EmployeePermission | 'ADMIN' }

export const navGroups: { label: string; items: NavItem[] }[] = [
  {
    label: '营业',
    items: [
      { path: '/dashboard', label: '工作台', icon: House, permission: 'DASHBOARD' },
      { path: '/order', label: '订单管理', icon: ClipboardList, permission: 'ORDER_VIEW' },
      { path: '/dispatch', label: '骑手与派单', icon: Package, permission: 'ADMIN' },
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
      { path: '/audit', label: '操作日志', icon: History, permission: 'ADMIN' },
      { path: '/inform', label: '通知中心', icon: Bell, permission: 'ORDER_VIEW' },
    ],
  },
]
export const nav = navGroups.flatMap(({ items }) => items)
export const editorRoutes = ['/employee/add', '/dish/add', '/setmeal/add']

export type CurrentAccess = EmployeeAccess

export function hasPermission(access: CurrentAccess, permission: NavItem['permission']) {
  // 平台账号只在平台站点操作，店长保留本店的派单和审计权限。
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
