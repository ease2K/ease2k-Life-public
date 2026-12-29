import assert from 'node:assert/strict'
import test from 'node:test'
import { renderPage } from './render-page.mjs'

// 账户设置直接打开重置表单，普通登录不需要重复输入。
test('新密码默认隐藏，确认框不进入提交数据', async t => {
  const { server, render } = await renderPage(t)
  const { Login } = await server.ssrLoadModule('/src/pages/auth/LoginPage.tsx')
  const html = render(Login, { pathname: '/login', state: { resetPassword: true } })
  const first = html.match(/<input[^>]*id="new-password"[^>]*>/)[0]
  assert.match(first, /name="password"/)
  assert.match(first, /type="password"/)
  assert.match(html, /<button type="button" aria-label="显示新密码"/)
  const confirm = html.match(/<input[^>]*id="confirm-password"[^>]*>/)[0]
  assert.match(confirm, /type="password"/)
  assert.match(confirm, /required/)
  assert.doesNotMatch(confirm, /name=/)
  assert.doesNotMatch(render(Login, '/login'), /确认新密码|显示新密码/)
})

// 两次输入必须完全一致，修改第一栏后也要重新校验，不能忽略尾部空格。
test('确认密码和强度校验同时通过才可保存', async t => {
  const { server } = await renderPage(t)
  const { checkNewPassword } = await server.ssrLoadModule('/src/pages/auth/LoginPage.tsx')
  const password = 'Test!123'
  assert.equal(checkNewPassword(password, '').ready, false)
  assert.equal(checkNewPassword(password, '').mismatch, false)
  assert.equal(checkNewPassword(password, password).ready, true)
  assert.equal(checkNewPassword(password + ' ', password).mismatch, true)
  assert.equal(checkNewPassword(password, password + 'x').ready, false)
  assert.equal(checkNewPassword('weak', 'weak').ready, false)
})
