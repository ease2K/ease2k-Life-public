import { ThemePicker } from '@life/admin-ui'
import { useState, type FormEvent } from 'react'
import { ArrowRight, Eye, EyeOff } from 'lucide-react'
import { api, type Session } from '../../api'
import { ErrorNotice, Field, useOperation } from '../../components/common/ui'
import { Brand } from '../../components/common/Brand'

// 登录表单和登录响应的校验提示。
const loginUsernameRequired = '请输入管理账号。'
const loginTokenMissing = '登录接口未返回有效凭证。'

export function Login({ onLogin, expired }: { onLogin: (value: Session) => void; expired: boolean }) {
  const [showPassword, setShowPassword] = useState(false)
  const operation = useOperation()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    void operation.run(async () => {
      const username = String(values.get('username')).trim()
      const password = String(values.get('password'))
      if (!username) throw new Error(loginUsernameRequired)
      const session = await api<Session>('/employee/login', { method: 'POST', body: { username, password } })
      if (!session?.token) throw new Error(loginTokenMissing)
      onLogin(session)
    })
  }

  return (
    <main className="login">
      <div className="login-cover">
        <div className="login-cover-copy"><h2>商家后台</h2><p>Life 店铺通过平台审核开通外卖后，店长在此管理菜单、订单和员工。</p></div>
      </div>
      <div className="login-body">
        <form className="login-form admin-entry" onSubmit={submit}>
          <div className="life-entry-head"><Brand /><ThemePicker /></div>
          <div><h1>商家后台登录</h1><p>平台、店长或员工账号均可登录，功能按角色显示。</p></div>
          <fieldset disabled={operation.busy}>
            <Field label="管理账号"><input name="username" autoComplete="username" placeholder="输入管理账号" required /></Field>
            <Field label="密码" controlId="login-password"><span className="password-field">
              <input id="login-password" name="password" autoComplete="current-password" type={showPassword ? 'text' : 'password'} placeholder="输入密码" required />
              <button className="icon-button" type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? '隐藏密码' : '显示密码'}>{showPassword ? <EyeOff size={18} /> : <Eye size={18} />}</button>
            </span></Field>
          </fieldset>
          <ErrorNotice message={operation.error || (expired ? '登录已过期，请重新登录。' : '')} />
          <button className="button primary login-submit" disabled={operation.busy}>{operation.busy ? '正在登录…' : '登录'}<ArrowRight size={18} /></button>
        </form>
      </div>
    </main>
  )
}
