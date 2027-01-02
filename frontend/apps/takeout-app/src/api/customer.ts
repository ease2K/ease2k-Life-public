import type { DeliveryCoupon, OrderReview, Refund } from '@life/shared-types'
import { couponPaths } from '@life/shared-api'
import { computed, signal } from '@preact/signals-react'
import { endpoint, shopId } from './platform'

// 会话变更提示与顾客请求的本地兜底文案。
const guestSessionExpired = '访客会话已失效，请刷新页面后重试。'
const customerConnectionFailed = '无法连接服务，请检查网络后重试。'
const customerSessionChanged = '当前顾客已切换，请刷新页面后重试。'
const customerOperationFailed = '操作失败，请重试。'
const customerServiceUnavailable = '顾客服务暂时不可用，请稍后重试。'
const customerCookieRequired = '请允许本站保存 Cookie，再使用地址簿或下单。'
const guestSessionCreateFailed = '暂时无法建立访客会话，请重试。'
const guestSessionChanged = '当前访客会话已变化，请刷新页面后再操作。'

interface IssuedSession { id: number; token: string }
interface CustomerSession extends IssuedSession { kind: 'guest' | 'life' }
interface GuestSessionResponse extends IssuedSession { created: boolean }
interface ApiResult<T> { code: number; msg?: string; data: T }
type Method = 'GET' | 'POST' | 'PUT' | 'DELETE'

const sessionKey = 'ease2k-Takeout:h5:session:v1'

function storeH5Session(value: CustomerSession | null) {
  try {
    if (value?.kind === 'life') sessionStorage.setItem(sessionKey, JSON.stringify(value))
    else sessionStorage.removeItem(sessionKey)
  } catch {
    // The current page can still use the in-memory session.
  }
}

function storedSession(): CustomerSession | null {
  try {
    const stored = sessionStorage.getItem(sessionKey)
    // 仅恢复 Life 会话，访客身份由服务端 Cookie 确认。
    const value = JSON.parse(stored ?? 'null') as CustomerSession | null
    if (value?.kind !== 'life' || !Number.isSafeInteger(value.id) || typeof value.token !== 'string') return null
    return value
  } catch {
    return null
  }
}

// 先处理 Life 跳转，再恢复旧身份，避免首个购物袋请求落到访客。
function initialSession(): CustomerSession | null {
  const [route, query] = window.location.hash.split('?')
  const params = new URLSearchParams(query)
  if (!params.has('life')) return storedSession()
  const selector = params.get('life') || ''
  const id = Number(selector.split('.')[0])
  // 标识本身不能鉴权，后端还会检查同一浏览器的 HttpOnly Cookie 和 Life 主会话。
  const valid = /^[1-9][0-9]*[.][a-f0-9-]{36}$/.test(selector) && Number.isSafeInteger(id)
  const current: CustomerSession = { kind: 'life', id: valid ? id : 0, token: valid ? 'life:' + selector : 'life:expired' }
  storeH5Session(current)
  params.delete('life')
  window.history.replaceState(window.history.state, '', route + (params.toString() ? '?' + params.toString() : ''))
  return current
}

const session = signal<CustomerSession | null>(!shopId ? null : initialSession())
export const customerSession = computed(() => session.value)

function setCustomerSession(value: CustomerSession | null) {
  session.value = value
  storeH5Session(value)
}

export class CustomerApiError extends Error {}

class SessionExpired extends Error {
  constructor() { super(guestSessionExpired) }
}

function sameCustomer(expected: CustomerSession | null, candidate = session.value) {
  return expected?.id === candidate?.id && expected?.kind === candidate?.kind
}

async function send<T>(path: string, method: Method, body?: object, current?: CustomerSession): Promise<T> {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 15_000)
  let response: Response
  try {
    response = await fetch(endpoint(path), {
      method,
      headers: {
        Accept: 'application/json',
        ...(body ? { 'Content-Type': 'application/json' } : {}),
        ...(current ? { authentication: current.token } : {}),
      },
      cache: 'no-store',
      credentials: 'same-origin',
      body: body ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    })
  } catch {
    throw new Error(customerConnectionFailed)
  } finally {
    clearTimeout(timer)
  }
  if (current && !sameCustomer(current)) throw new CustomerApiError(customerSessionChanged)
  if (current && response.status === 401) throw new SessionExpired()
  const result = await response.json().catch(() => null) as ApiResult<T> | null
  if (current && !sameCustomer(current)) throw new CustomerApiError(customerSessionChanged)
  if (response.ok && result?.code === 1) return result.data
  if (response.ok && result?.code === 0) throw new CustomerApiError(result.msg || customerOperationFailed)
  throw new Error(customerServiceUnavailable)
}

let guestLookup: Promise<CustomerSession | null> | undefined

function lookupGuest(create: boolean) {
  if (guestLookup) return guestLookup

  const startSession = session.value
  const exchange = (allowCreate: boolean) =>
    send<GuestSessionResponse | null>('/user/user/h5/guest', 'POST', { create: allowCreate })
  const lookup = async (): Promise<CustomerSession | null> => {
    if (!sameCustomer(startSession)) return session.value
    const result = await exchange(create)
    if (!sameCustomer(startSession)) return session.value
    if (!result) return null
    if (result.created) {
      const restored = await exchange(false)
      if (!sameCustomer(startSession)) return session.value
      if (restored?.id !== result.id) throw new Error(customerCookieRequired)
      return { id: restored.id, token: restored.token, kind: 'guest' }
    }
    return { id: result.id, token: result.token, kind: 'guest' }
  }

  const locks = globalThis.navigator?.locks
  // 等待锁内异步查询完成后再发布会话。
  guestLookup = (locks ? locks.request('ease2k-h5-guest', lookup) : lookup())
    .then(async result => {
      const found = await result
      if (!sameCustomer(startSession)) return session.value
      if (found) setCustomerSession(found)
      return found
    })
    .finally(() => { guestLookup = undefined })
  return guestLookup
}

export function restoreGuestSession() {
  return session.value ? Promise.resolve(session.value) : lookupGuest(false)
}

async function requireCustomerSession() {
  if (session.value) return session.value
  // A pending restore from the menu may finish without finding an existing visitor.
  const found = await lookupGuest(true) ?? await lookupGuest(true)
  if (!found) throw new Error(guestSessionCreateFailed)
  return found
}

async function request<T>(path: string, method: Method = 'GET', body?: object): Promise<T> {
  const current = await requireCustomerSession()
  try {
    return await send<T>(path, method, body, current)
  } catch (reason) {
    if (!(reason instanceof SessionExpired)) throw reason
    if (!sameCustomer(current)) throw new CustomerApiError(customerSessionChanged)
    if (current.kind === 'life') {
      // 失效后锁定当前页，只有显式退出点餐才允许恢复访客购物袋。
      setCustomerSession({ id: 0, kind: 'life', token: 'life:expired' })
      throw new CustomerApiError('Life 登录已失效，请从 Life 重新进入，或在菜单中退出点餐。')
    }
    const renewed = session.value?.token !== current.token ? session.value : await lookupGuest(false)
    if (!sameCustomer(current, renewed)) {
      if (!renewed && sameCustomer(current)) setCustomerSession(null)
      throw new CustomerApiError(guestSessionChanged)
    }
    if (!renewed) throw reason
    return send<T>(path, method, body, renewed)
  }
}

export interface AddressInput {
  consignee: string
  sex: string
  phone: string
  provinceCode: string
  provinceName: string
  cityCode: string
  cityName: string
  districtCode: string
  districtName: string
  detail: string
  label: string
}

export interface Address extends AddressInput { id: number; isDefault: number }

const addressPath = '/user/addressBook'
export const listAddresses = () => request<Address[]>(`${addressPath}/list`)
export const getAddress = (id: number) => request<Address>(`${addressPath}/${id}`)
export const saveAddress = (address: AddressInput, id?: number) => id === undefined
  ? request<void>(addressPath, 'POST', address)
  : request<void>(addressPath, 'PUT', { ...address, id })
export const removeAddress = (id: number) => request<void>(`${addressPath}?id=${id}`, 'DELETE')
export const setDefaultAddress = (id: number) => request<void>(`${addressPath}/default`, 'PUT', { id })

export function addressText(address: AddressInput) {
  const city = ['市辖区', '县', address.provinceName].includes(address.cityName) ? '' : address.cityName
  return [address.provinceName, city, address.districtName, address.detail].filter(Boolean).join('')
}

export const addressLabels: Record<string, string> = { '1': '公司', '2': '家', '3': '学校' }

export interface CartSelection { dishId?: number; setmealId?: number; dishFlavor?: string | null }
export interface CartItem extends CartSelection {
  id: number
  name: string
  amount: number | string
  number: number
}

const cartPath = '/user/shoppingCart'
export const listCart = () => request<CartItem[]>(`${cartPath}/list`)
// 写操作直接返回最新购物袋，批量导入只提交规格及目标数量。
export const importCart = (items: (CartSelection & { quantity: number })[]) =>
  request<CartItem[]>(`${cartPath}/batch`, 'POST', items)
export const changeCart = (item: CartSelection, change: -1 | 1) =>
  request<CartItem[]>(`${cartPath}/${change === 1 ? 'add' : 'sub'}`, 'POST', item)
export const clearCustomerCart = () => request<CartItem[]>(`${cartPath}/clean`, 'DELETE')

// 活动门槛和抵扣金额均以分展示，提交只传编号。
export type { DeliveryCoupon }
export const listCoupons = () => request<DeliveryCoupon[]>(couponPaths.available)

// 金额均为分。试算标识用于提交复核，客户端无需提交定价。
export interface OrderFees { subtotal: number; delivery: number; packing: number; discount: number; total: number }
export interface Quote { fees: OrderFees; quoteKey: string }
export interface OrderInput {
  couponId?: number
  addressBookId: number
  remark: string
  estimatedDeliveryTime: string
  deliveryStatus: number
  tablewareStatus: number
  tablewareNumber: number
  quoteKey: string
}

export interface SubmittedOrder { id: number; orderNumber: string; orderAmount: number | string }
interface OrderItem { id: number; name: string; dishFlavor?: string; amount: number | string; number: number }
// 仅接收对顾客可见的订单状态。
export interface OrderEvent { eventType: string; fromStatus?: number; toStatus?: number; occurredAt: string }
export interface CustomerOrder {
  id: number
  number: string
  orderTime: string
  status: number
  payStatus: number
  // 模拟支付为 3，其他渠道的历史订单不开放售后。
  payMethod?: number
  amount: number | string
  address: string
  consignee?: string
  phone?: string
  remark?: string
  cancelReason?: string
  rejectionReason?: string
  estimatedDeliveryTime?: string
  deliveryStatus?: number
  packAmount: number
  fees?: OrderFees
  tablewareStatus?: number
  tablewareNumber?: number
  orderDishes?: string
  orderDetailList?: OrderItem[]
}

const orderPath = '/user/order'
export const quoteOrder = (input: Pick<OrderInput, 'addressBookId' | 'couponId' | 'deliveryStatus' | 'estimatedDeliveryTime'>) =>
  request<Quote>(`${orderPath}/quote`, 'POST', input)
export const submitOrder = (input: OrderInput) => request<SubmittedOrder>(`${orderPath}/submit`, 'POST', input)
export const getOrder = (id: number) => request<CustomerOrder>(`${orderPath}/orderDetail/${id}`)
// 进度仅包含公开状态和已接单骑手姓名。
export const getDeliveryProgress = (id: number) =>
  request<{ state: string; name?: string }>(orderPath + '/' + id + '/delivery')
export const getOrderTimeline = (id: number) => request<OrderEvent[]>(`${orderPath}/timeline/${id}`)
export const orderPageSize = 10
export const listOrders = (page: number, status?: number) => request<{ records: CustomerOrder[]; total: number }>(
  `${orderPath}/historyOrders?page=${page}&pageSize=${orderPageSize}${status === undefined ? '' : `&status=${status}`}`,
)
export const payOrder = (orderNumber: string) => request<void>(`${orderPath}/payment`, 'PUT', { orderNumber })
export const cancelOrder = (id: number) => request<void>(`${orderPath}/cancel/${id}`, 'PUT')
// 金额均为分。确认时原样回传整份预览，由服务端重新计算并核对。
export interface ReorderLine {
  id: number
  name: string
  flavor?: string | null
  quantity: number
  existing: number
  previous: number
  price?: number | null
  reason?: string | null
}
export const previewReorder = (id: number) => request<ReorderLine[]>(`${orderPath}/${id}/reorder/preview`, 'POST')
export const confirmReorder = (id: number, lines: ReorderLine[]) =>
  request<CartItem[]>(`${orderPath}/${id}/reorder/confirm`, 'POST', lines)
export const remindOrder = (id: number) => request<void>(`${orderPath}/reminder/${id}`)

export { customerOrderLabels as orderStatuses } from '@life/shared-types'

export function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请稍后重试。'
}

// 评价以服务端核实的已完成订单为准，查询失败不能当成未评价。
export const getOrderReview = (id: number) =>
  request<{ review?: OrderReview }>(`${orderPath}/${id}/review`)
export const publishOrderReview = (id: number, rating: number, content: string) =>
  request<OrderReview>(`${orderPath}/${id}/review`, 'POST', { rating, content })

// 未申请时只返回实付上限，提交后重新查询服务端状态。
export const getRefund = (id: number) =>
  request<Refund | { paid: number | string; state?: never }>(orderPath + '/' + id + '/refund')
export const applyRefund = (id: number, amount: string, reason: string) =>
  request<void>(orderPath + '/' + id + '/refund', 'POST', { amount, reason })
export const appealRefund = (id: number, reason: string) =>
  request<void>(orderPath + '/' + id + '/refund/appeal', 'POST', { reason })
