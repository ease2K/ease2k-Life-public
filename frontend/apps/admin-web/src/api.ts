// 接口未返回错误文案时，使用对应的本地提示。
const apiFeatureUnavailable = '当前后端尚未提供此功能。'
const apiConnectionFailed = '无法连接管理接口，请确认后端服务已启动。'
const apiSessionExpired = '登录已过期，请重新登录。'
const apiPermissionDenied = '当前账号没有此功能的权限。'
const apiUnavailable = (status: number) => `管理接口暂时不可用（${status}）。`
const apiRequestFailed = (status: number) => `请求失败（${status}）。`
const reportExportFailed = '导出报表失败。'

export type Id = number | string

export interface Session {
  id: Id
  userName: string
  name: string
  token: string
}

export const employeePermissions = [
  { code: 'DASHBOARD', label: '工作台' },
  { code: 'ORDER_VIEW', label: '查看订单和接收通知' },
  { code: 'ORDER_PROCESS', label: '接单、派送和完成订单' },
  { code: 'ORDER_CANCEL', label: '拒单、取消及相应退款' },
  { code: 'CATALOG_VIEW', label: '查看菜单和库存' },
  { code: 'CATALOG_EDIT', label: '编辑商品、价格和分类' },
  { code: 'STOCK_EDIT', label: '调整库存' },
  { code: 'REPORTS', label: '数据统计' },
  { code: 'SHOP_STATUS', label: '切换营业状态' },
] as const

export type EmployeePermission = typeof employeePermissions[number]['code']

// 管理端根据账号类型和业务权限显示对应功能。
// 将旧整组授权展开为独立选项，保存时不再附带隐含整组写权限的旧代码。
export function expanded(codes: string[] = []): EmployeePermission[] {
  const enabled = new Set(codes)
  if (enabled.has('ORDERS')) ['ORDER_VIEW', 'ORDER_PROCESS', 'ORDER_CANCEL'].forEach(code => enabled.add(code))
  if (enabled.has('CATALOG')) ['CATALOG_VIEW', 'CATALOG_EDIT', 'STOCK_EDIT'].forEach(code => enabled.add(code))
  return employeePermissions.map(item => item.code).filter(code => enabled.has(code))
}

export interface EmployeeAccess {
  mustChange?: boolean
  role?: 'PLATFORM' | 'OWNER' | 'STAFF'
  admin: boolean
  permissions: EmployeePermission[]
}

export interface Page<T> {
  total: number
  records: T[]
}

export interface Employee {
  lastLogin?: string
  lastIp?: string
  mustChange?: boolean
  // 列表返回账号角色与当前授权，详情仍兼容旧版接口。
  role?: 'OWNER' | 'STAFF'
  permissions?: EmployeePermission[]
  id: Id
  name: string
  username: string
  phone: string
  sex: string
  idNumber: string
  status: number
  updateTime?: string
}

export interface Category {
  id: Id
  name: string
  sort: number
  type: number
  status: number
  updateTime?: string
}

export interface Flavor {
  name: string
  value: string
}

export interface SetmealDish {
  dishId: Id
  name: string
  price: number
  copies: number
}

export interface Product {
  id: Id
  name: string
  categoryId: Id
  categoryName?: string
  price: number
  status: number
  description?: string
  image: string
  updateTime?: string
  flavors?: Flavor[]
  setmealDishes?: SetmealDish[]
}

export interface Order {
  id: Id
  number: string
  status: number
  orderTime: string
  amount: number
  phone?: string
  address?: string
  consignee?: string
  remark?: string
  orderDishes?: string
  cancelReason?: string
  rejectionReason?: string
  payStatus?: number
  checkoutTime?: string
  estimatedDeliveryTime?: string
  deliveryTime?: string
  // 订单提交时的费用快照，单位分。
  fees?: { delivery: number; packing: number; discount: number }
  packAmount?: number
  tablewareNumber?: number
  tablewareStatus?: number
  orderDetailList?: { id: Id; name: string; dishFlavor?: string; number: number; amount: number }[]
}

type Query = Record<string, string | number | undefined>
interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  query?: Query
  body?: object
  signal?: AbortSignal
}

const sessionKey = 'ease2k-admin-react-session'

export class ApiUnavailableError extends Error {
  constructor() {
    super(apiFeatureUnavailable)
  }
}

export function readSession(): Session | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(sessionKey) ?? 'null')
    return value && typeof value.token === 'string' && value.token ? value : null
  } catch {
    return null
  }
}

export function saveSession(session: Session | null) {
  if (session) sessionStorage.setItem(sessionKey, JSON.stringify(session))
  else sessionStorage.removeItem(sessionKey)
}

async function request(path: string, { method = 'GET', query, body, signal }: RequestOptions = {}) {
  const url = new URL(`/api${path}`, window.location.origin)
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== '') url.searchParams.set(key, String(value))
  }

  const session = readSession()
  const form = body instanceof FormData
  const headers = new Headers()
  if (session) headers.set('token', session.token)
  if (body && !form) headers.set('Content-Type', 'application/json')

  let response: Response
  try {
    response = await fetch(url, { method, headers, body: form ? body : JSON.stringify(body), signal })
  } catch (error) {
    if (signal?.aborted) throw error
    throw new Error(apiConnectionFailed)
  }

  if (response.status === 401 && session) {
    if (readSession()?.token === session.token) {
      saveSession(null)
      window.dispatchEvent(new Event('ease2k-session-expired'))
    }
    throw new Error(apiSessionExpired)
  }
  // 权限被修改后刷新当前账号状态，避免继续显示已失效的功能。
  if (response.status === 403) {
    if (session && path !== '/employee/me' && readSession()?.token === session.token) {
      window.dispatchEvent(new Event('ease2k-access-changed'))
    }
    const result = await response.json().catch(() => null)
    throw new Error(result?.msg || apiPermissionDenied)
  }
  if (response.status === 404 || response.status === 405) {
    throw new ApiUnavailableError()
  }
  if (response.status >= 500 || !response.headers.get('content-type')) {
    throw new Error(apiUnavailable(response.status))
  }
  return response
}

export async function api<T = void>(path: string, options?: RequestOptions): Promise<T> {
  const response = await request(path, options)
  const result = await response.json().catch(() => null)
  if (!response.ok || result?.code !== 1) {
    throw new Error(result?.msg || result?.message || apiRequestFailed(response.status))
  }
  return result.data as T
}

export async function exportReport({ begin, end }: { begin: string; end: string }) {
  const response = await request('/report/export', { query: { begin, end } })
  if (!response.ok || response.headers.get('content-type')?.includes('json')) {
    const result = await response.json().catch(() => null)
    throw new Error(result?.msg || reportExportFailed)
  }
  const url = URL.createObjectURL(await response.blob())
  const link = document.createElement('a')
  link.href = url
  link.download = `运营数据报表_${begin}_${end}.xlsx`
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请稍后重试。'
}
