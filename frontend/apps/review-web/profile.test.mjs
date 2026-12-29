import assert from 'node:assert/strict'
import test from 'node:test'
import { createElement as h } from 'react'
import { renderPage } from './render-page.mjs'

test('设置页回显当前账号并保留安全操作，日历按服务端闰月标出已签到日', async t => {
  const { server, client, render } = await renderPage(t)
  const { Profile } = await server.ssrLoadModule('/src/pages/user/ProfilePage.tsx')
  const { SignCalendar } = await server.ssrLoadModule('/src/pages/user/SignCalendar.tsx')
  client.setQueryData(['me'], { id: 7, nickName: '测试昵称', icon: '/icons/7/test.jpg' })
  const settings = render(() => h(Profile, { settings: true }), '/settings')
  assert.match(settings, /value="测试昵称"/)
  assert.match(settings, /\/imgs\/icons\/7\/test.jpg/)
  assert.match(settings, /设置或重置密码/)
  assert.match(settings, /退出登录/)
  client.setQueryData(['sign-calendar', 0], { today: '2024-02-29', month: '2024-02', days: [1, 29] })
  const html = render(SignCalendar)
  assert.equal(html.match(/data-signed="true"/g)?.length, 2)
  assert.match(html, /aria-current="date">29/)
  assert.doesNotMatch(html, />30</)
})
