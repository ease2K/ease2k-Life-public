export type Session = { id: number | string; name: string; token: string }
export type Profile = { online: boolean; district: string; capacity: number }
type Ticket = { id: number; revision: number; number: string; district: string }
export type Task = Ticket & (
  | { state: 'OFFERED'; seconds: number }
  | { state: 'ACCEPTED' | 'PICKED'; phone?: string; consignee?: string; address?: string }
)
export type Desk = { profile: Profile; tasks: Task[] }
export type Action = 'ACCEPT' | 'REJECT' | 'PICKUP' | 'DELIVER'
export class AccessDenied extends Error {}
export const riderKey = 'life-rider-session'
export const mine = '/dispatch/mine'
const denied = '当前账号没有骑手资格，请联系本店店长。'

// 接单前只有区县和剩余时间，个人信息与任务均不写入浏览器存储。
export async function api<T>(path: string, token: string, method = 'GET', body?: object, signal?: AbortSignal) {
  const headers = new Headers()
  if (token) headers.set('token', token)
  if (body) headers.set('Content-Type', 'application/json')
  // 移动端浏览器可能不支持 AbortSignal.any，显式合并超时和页面退出。
  const request = new AbortController()
  const cancel = () => request.abort()
  if (signal?.aborted) cancel()
  signal?.addEventListener('abort', cancel, { once: true })
  const timer = setTimeout(cancel, 15000)
  let result
  let response: Response
  try {
    response = await fetch('/api' + path, {
      method, headers, cache: 'no-store', body: JSON.stringify(body),
      signal: request.signal,
    })
    result = await response.json().catch(() => null)
  } catch {
    throw Error('网络连接异常，请检查连接后重试。')
  } finally {
    clearTimeout(timer)
    signal?.removeEventListener('abort', cancel)
  }
  if (token && response.status === 401) throw new AccessDenied('登录已过期，请重新登录。')
  if (token && response.status === 403) throw new AccessDenied(denied)
  if (!response.ok || result?.code !== 1) throw Error(result?.msg || '服务暂不可用，请稍后重试。')
  return result.data as T
}

// 首次改密也要先确认员工是本店骑手，店长、平台和普通员工均不得进入。
export async function checkAccess(token: string, signal?: AbortSignal) {
  const access = await api<{ role: string; mustChange: boolean }>('/employee/me', token, 'GET', undefined, signal)
  if (access.role !== 'STAFF' ||
      await api<boolean>('/employee/rider-access', token, 'GET', undefined, signal) !== true) {
    throw new AccessDenied(denied)
  }
  return access.mustChange ? 'password' : 'desk'
}

export async function fetchDesk(token: string, signal: AbortSignal) {
  const desk = await api<Partial<Desk>>(mine, token, 'GET', undefined, signal)
  if (!desk.profile) throw new AccessDenied(denied)
  if (!Array.isArray(desk.tasks)) throw Error('未能读取配送任务，请刷新。')
  return { profile: desk.profile, tasks: desk.tasks }
}

export const actions = {
  OFFERED: { label: '待接单', action: 'ACCEPT' },
  ACCEPTED: { label: '待取餐', action: 'PICKUP' },
  PICKED: { label: '配送中', action: 'DELIVER' },
} as const

// 只提交被点击任务的原始版本，过期操作由服务端拒绝，前端不自动重放。
export function taskPath(task: Task, action: Action) {
  if (action !== actions[task.state]?.action && !(task.state === 'OFFERED' && action === 'REJECT')) {
    throw Error('配送状态已变化，请刷新。')
  }
  return mine + '/' + task.id + '?revision=' + task.revision + '&action=' + action
}

export function remaining(seconds: number, received: number, now: number) {
  return Math.max(0, seconds - Math.floor(Math.max(0, now - received) / 1000))
}
