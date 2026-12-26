export type Session = { id: number | string; userName: string; token: string }
export type Access = { role?: string; mustChange?: boolean }
export const sessionKey = 'ease2k-review-admin'
export const services = { NEW: '未开通', ENABLED: '已开通', DISABLED: '已停用' }
export const states = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回', CLOSED: '其他渠道已开通' }
export type Shop = {
  id: number; name: string; city: string; address: string
  service: keyof typeof services; business?: 'OPEN' | 'CLOSED' | 'UNKNOWN'
}
export type Application = {
  id: number; shopId: number; shopName: string; address: string; state: keyof typeof states
  contact: string; phone: string; statement: string; createdAt: string; note?: string
}
export type Page<T> = { total: number; records: T[] }
export type Filters = Record<string, string>
export const pageSize = 10

export function readSession(): Session | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(sessionKey) ?? 'null')
    return value?.id && typeof value.token === 'string' && value.token ? value : null
  } catch {
    return null
  }
}

// 仅信任服务端本次返回的角色，必须改密时不提供业务路由。
export function routes(access: Access) {
  if (access.role !== 'PLATFORM') return []
  return access.mustChange ? ['password'] : ['overview', 'audience', 'merchants', 'trade', 'content', 'shops', 'categories', 'regions', 'blogs', 'comments', 'users', 'reports', 'vouchers', 'applications', 'password']
}

export function listPath(resource: 'shops' | 'applications', page: number, filters: Filters) {
  const params = new URLSearchParams({ page: String(page), pageSize: String(pageSize) })
  for (const [key, value] of Object.entries(filters)) {
    if (value.trim()) params.set(key, value.trim())
  }
  return '/platform/' + resource + '?' + params
}

export function serviceRequest(shop: Shop, username: string) {
  const path = '/platform/shops/' + shop.id + '/takeout'
  if (shop.service === 'NEW') return { path, method: 'POST', body: { username: username.trim() } }
  if (shop.service !== 'ENABLED' && shop.service !== 'DISABLED') throw new Error('请刷新商铺状态')
  return { path, method: 'PUT', body: { enabled: shop.service === 'DISABLED' } }
}

export function decisionRequest(id: number, approve: boolean, note: string, username: string) {
  if (!note.trim()) throw new Error('请填写审核意见')
  return {
    path: '/platform/applications/' + id + '/decision', method: 'POST',
    body: approve ? { decision: 'APPROVE', note: note.trim(), username: username.trim() }
      : { decision: 'REJECT', note: note.trim() },
  }
}

export function message(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请稍后重试'
}

type Request = { path: string; method?: string; body?: object; signal?: AbortSignal }
export async function api<T>({ path, method = 'GET', body, signal }: Request, token = readSession()?.token): Promise<T> {
  const login = path === '/employee/login'
  if (!login && !token) throw new Error('请重新登录')
  const headers = new Headers()
  if (token && !login) headers.set('token', token)
  if (body) headers.set('Content-Type', 'application/json')
  const response = await fetch('/api' + path, {
    headers, signal, method, body: JSON.stringify(body), cache: 'no-store',
  }).catch(() => { throw new Error('无法连接管理服务，请检查网络后重试') })
  // 旧账号的迟到响应不能让新登录的管理员退出。
  if (!login && [401, 403].includes(response.status) && token === readSession()?.token) {
    window.dispatchEvent(new Event('review-admin-expired'))
  }
  const result = await response.json().catch(() => null)
  if (!response.ok || result?.code !== 1) throw new Error(result?.msg || '管理请求失败，请稍后重试')
  return result.data
}

// 只查点评身份，避免混入商户员工和外卖账号。
export function reviewUsersPath(keyword: string, reportedOnly: boolean, page: number, banned = '') {
  const params = new URLSearchParams({ page: String(page) })
  if (keyword.trim()) params.set('keyword', keyword.trim())
  if (banned) params.set('banned', banned)
  if (reportedOnly) params.set('reportedOnly', 'true')
  return '/platform/review-users?' + params
}

export function reportsPath(state: string, author: string, page: number) {
  const params = new URLSearchParams({ state, page: String(page) })
  if (author.trim()) params.set('author', author.trim())
  return '/platform/review-reports?' + params
}
