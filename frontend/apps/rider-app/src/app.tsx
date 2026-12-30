import '@life/shared-theme'
import './style.css'
import { getMode, subscribeTheme, themeButton } from '@life/shared-theme/mode'
import { Bike, LogOut } from 'lucide-react'
import { useCallback, useEffect, useState, useSyncExternalStore, type FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { AccessDenied, api, checkAccess, riderKey, type Session } from './dispatch'
import { RiderDesk } from './desk'

function saved(): Session | null {
  try {
    const item = JSON.parse(sessionStorage.getItem(riderKey) || 'null')
    return item?.token && item.id ? item : null
  } catch {
    return null
  }
}

function App() {
  const mode = useSyncExternalStore(subscribeTheme, getMode)
  const [session, setSession] = useState(saved)
  const [page, setPage] = useState<'checking' | 'password' | 'desk'>('checking')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const logout = useCallback((message = '', revoke = true) => {
    // 断网时仍清除本机凭据，退出登录与切换接单状态互相独立。
    if (session && revoke) void api('/employee/logout', session.token, 'POST').catch(() => {})
    sessionStorage.removeItem(riderKey)
    setSession(null)
    setPage('checking')
    setError(message)
    setNotice('')
  }, [session])

  useEffect(() => {
    if (!session) return
    const request = new AbortController()
    checkAccess(session.token, request.signal).then(next => {
      if (request.signal.aborted) return
      sessionStorage.setItem(riderKey, JSON.stringify(session))
      setPage(next)
    }).catch(e => {
      if (!request.signal.aborted) logout(e instanceof AccessDenied ? e.message : '无法核验骑手身份，请重新登录。')
    })
    return () => request.abort()
  }, [session, logout])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    const form = new FormData(event.currentTarget)
    const value = (key: string) => String(form.get(key) || '')
    setBusy(true)
    setError('')
    setNotice('')
    try {
      if (!session) {
        const login = await api<Session>('/employee/login', '', 'POST', {
          username: value('username').trim(), password: value('password'),
        })
        if (!login?.id || !login.token) throw Error('未收到有效凭证，请重试。')
        setSession({ id: login.id, name: login.name, token: login.token })
      } else {
        const newPassword = value('newPassword')
        if (newPassword !== value('confirm')) throw Error('两次输入的新密码不一致。')
        await api('/employee/editPassword', session.token, 'PUT', {
          empId: session.id, oldPassword: value('password'), newPassword,
        })
        // 改密已使原令牌失效，只清理本机会话，避免重复退出返回 401。
        logout('', false)
        setNotice('密码已更新，请使用新密码登录。')
      }
    } catch (e) {
      if (e instanceof AccessDenied) logout(e.message)
      else setError(e instanceof Error ? e.message : '操作失败，请重试。')
    } finally {
      setBusy(false)
    }
  }

  return <main>
    <header>
      <strong><Bike aria-hidden />Life 骑手</strong>
      <button {...themeButton(mode)} />
      {session && <button className="text" disabled={busy} onClick={() => logout()}><LogOut size={18} />退出</button>}
    </header>
    {session && page === 'desk' ? <RiderDesk session={session} logout={logout} /> :
      session && page === 'checking' ? <p role="status">正在核验骑手资格…</p> :
      <form key={page} onSubmit={submit}>
        <div className="route" aria-hidden="true"><Bike size={60} strokeWidth={1.6} /></div>
        <h1>{session ? '设置新密码' : '骑手登录'}</h1>
        <p>{session ? '使用初始密码登录后，请先修改密码。' : '使用店长开通配送权限的员工账号登录。'}</p>
        <fieldset disabled={busy}>
          {!session && <label>员工账号<input name="username" required autoComplete="username" autoCapitalize="none" /></label>}
          <label>{session ? '当前密码' : '密码'}<input name="password" type="password" required autoComplete="current-password" /></label>
          {session && <>
            <label>新密码<input name="newPassword" type="password" minLength={6} required autoComplete="new-password" /></label>
            <small>至少 6 个字符，包含大小写字母、数字和英文标点。</small>
            <label>确认新密码<input name="confirm" type="password" minLength={6} required autoComplete="new-password" /></label>
          </>}
          {error && <p className="life-error" role="alert">{error}</p>}
          {notice && <p className="life-success" role="status">{notice}</p>}
          <button className="primary">{busy ? '请稍候…' : session ? '保存并重新登录' : '登录'}</button>
        </fieldset>
      </form>}
  </main>
}

createRoot(document.getElementById('app')!).render(<App />)
