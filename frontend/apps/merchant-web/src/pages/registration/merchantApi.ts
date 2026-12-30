import type { Session } from '../../types/merchant'

// 独立商家会话只在本标签页保留，员工和顾客凭证不会发送到这里。
export const merchantKey = 'life-merchant-token'
export const expiredEvent = 'life-merchant-expired'

type Options = { method?: 'POST' | 'PUT'; body?: object; signal?: AbortSignal }

export async function merchantApi<T = void>(token: string, path: string, options: Options = {}): Promise<T> {
  const { method = 'GET', body, signal } = options
  const headers = new Headers()
  if (token) {
    if (sessionStorage.getItem(merchantKey) !== token) throw Error('登录已变更，请重新登录。')
    headers.set('X-Merchant-Token', token)
  }
  if (body && !(body instanceof FormData)) headers.set('Content-Type', 'application/json')
  const response = await fetch('/merchant-api/' + path, {
    method, headers, signal, body: body instanceof FormData ? body : JSON.stringify(body),
  }).catch(() => { throw Error('无法连接商家服务，请检查网络后重试。') })
  if (response.status === 401 && token && token === sessionStorage.getItem(merchantKey)) {
    sessionStorage.removeItem(merchantKey)
    window.dispatchEvent(new Event(expiredEvent))
  }
  const result = await response.json().catch(() => null)
  if (!response.ok || !result?.success) throw Error(result?.errorMsg || '商家服务暂时不可用，请稍后再试。')
  return result.data
}

// 只有经商家中心换取的经营会话才允许返回商家中心，保留旧店长和员工的独立登录。
export type StoreSession = Session & { linked?: boolean }

export async function enterStore(token: string): Promise<StoreSession> {
  const session = await merchantApi<Session>(token, 'enter', { method: 'POST' })
  // 账号可能在请求期间退出，迟到的成功响应不能重新打开门店。
  if (sessionStorage.getItem(merchantKey) !== token) throw Error('登录已变更，请重新登录。')
  if (!session?.token || !session.id) throw Error('未收到有效的经营凭证，请重试。')
  return { ...session, linked: true }
}

export function logoutMerchant() {
  const token = sessionStorage.getItem(merchantKey)
  if (!token) return
  // 注销请求使用旧令牌，立即清理本地身份，断网时也能退出。
  void merchantApi(token, 'logout', { method: 'POST' }).catch(() => {})
  sessionStorage.removeItem(merchantKey)
}
