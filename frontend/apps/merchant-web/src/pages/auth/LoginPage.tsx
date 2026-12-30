import { ThemePicker } from '@life/admin-ui'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { ArrowRight, Eye, EyeOff } from 'lucide-react'
import { api, type Session } from '../../api'
import { ErrorNotice, Field, useOperation } from '../../components/common/ui'
import { Brand } from '../../components/common/Brand'
import { merchantApi } from '../registration/merchantApi'

type LoginProps = { expired: boolean } & (
  { onLogin: (value: Session) => void } |
  { register: boolean; onMerchant: (token: string) => void }
)

export function Login(props: LoginProps) {
  const [showPassword, setShowPassword] = useState(false)
  const operation = useOperation()
  // 切换登录页后旧请求即便返回，也不能覆盖当前账号。
  const mounted = useRef(true)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])
  const merchant = 'onMerchant' in props
  const register = merchant && props.register

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    void operation.run(async () => {
      const username = String(values.get('username')).trim()
      const password = String(values.get('password'))
      if (!username) throw new Error('请输入账号。')
      if (merchant) {
        if (register) {
          if (!/^[!-~]{10,64}$/.test(password) || !/[a-z]/.test(password) || !/[A-Z]/.test(password)
              || !/[0-9]/.test(password) || !/[^a-zA-Z0-9]/.test(password)) {
            throw Error('密码需要 10 至 64 位，包含大小写字母、数字和英文标点，不能含空格。')
          }
          if (password !== values.get('confirm')) throw Error('两次输入的密码不一致。')
        }
        const body = register ? { username, password, phone: values.get('phone') } : { username, password }
        const token = await merchantApi<string>('', register ? 'register' : 'login', { method: 'POST', body })
        if (!token) throw Error('未收到有效凭证，请重新登录。')
        if (mounted.current) props.onMerchant(token)
        return
      }
      const session = await api<Session>('/employee/login', { method: 'POST', body: { username, password } })
      if (!session?.token) throw new Error('登录接口未返回有效凭证。')
      if (mounted.current) props.onLogin(session)
    })
  }

  return (
    <main className="login">
      <div className="login-cover">
        <div className="login-cover-copy">
          <h2>{merchant ? 'Life 商家中心' : '门店工作台'}</h2>
          <p>{merchant ? '从开店申请到外卖经营，使用同一个商家账号。'
            : '外卖店长和员工在这里管理菜单、订单和配送。'}</p>
        </div>
      </div>
      <div className="login-body">
        <form className="login-form admin-entry" onSubmit={submit}>
          <div className="life-entry-head"><Brand /><ThemePicker /></div>
          <div><h1>{register ? '注册商家' : merchant ? '商家登录' : '店长与员工登录'}</h1>
            <p>{register ? '先设置独立的商家账号，下一步填写店铺资料。'
              : merchant ? '查看开店进度、维护店铺资料和管理外卖。' : '使用原有店长账号或店内员工账号登录。'}</p>
          </div>
          <fieldset disabled={operation.busy}>
            <Field label={merchant ? '商家账号' : '门店账号'}><input name="username" autoComplete="username"
              placeholder={register ? '字母开头，4 至 20 位字母、数字或下划线' : '输入账号'}
              pattern={register ? '[A-Za-z][A-Za-z0-9_]{3,19}' : undefined} required /></Field>
            {register && <Field label="联系手机"><input name="phone" type="tel" autoComplete="tel" required
              maxLength={11} pattern="1[3-9][0-9]{9}" placeholder="11 位手机号" /></Field>}
            <Field label="密码" controlId="login-password"><span className="password-field">
              <input id="login-password" name="password" autoComplete={register ? 'new-password' : 'current-password'}
                type={showPassword ? 'text' : 'password'} placeholder="输入密码" required />
              <button className="icon-button" type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? '隐藏密码' : '显示密码'}>{showPassword ? <EyeOff size={18} /> : <Eye size={18} />}</button>
            </span></Field>
            {register && <>
              <small className="muted">10 至 64 位，含大小写字母、数字和英文标点，不含空格。</small>
              <Field label="确认密码"><input name="confirm" type="password" autoComplete="new-password" required placeholder="再次输入密码" /></Field>
            </>}
          </fieldset>
          <ErrorNotice message={operation.error || (props.expired ? '登录已过期，请重新登录。' : '')} />
          <button className="button primary login-submit" disabled={operation.busy}>
            {operation.busy ? '正在处理…' : register ? '注册并填写店铺资料' : '登录'}<ArrowRight size={18} />
          </button>
          <nav className="login-links" aria-label="切换登录入口">
            {merchant && !register && <a href="#/register">注册商家</a>}
            {(!merchant || register) && <a href="#/merchant">商家登录</a>}
            {merchant && !register && <a href="#/login">原店长与员工登录</a>}
          </nav>
        </form>
      </div>
    </main>
  )
}
