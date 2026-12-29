import assert from 'node:assert/strict'
import test from 'node:test'
import { createElement as h } from 'react'
import { renderPage } from './render-page.mjs'

// 旧分类链接继续使用原始 ID，后台新增类型也有入口。
test('发现和商户沿用同一分类顺序，缺少美食分类时自动选择首个可用分区', async t => {
  const { server, client, render } = await renderPage(t)
  const { Categories } = await server.ssrLoadModule('/src/components/shop/ShopDiscovery.tsx')
  client.setQueryData(['types'], [
    { id: 10, name: '美睫·美甲' }, { id: 99, name: '宠物' },
    { id: 9, name: '轰趴馆' }, { id: 8, name: '酒吧' },
  ])
  const home = render(() => h(Categories, { home: true }))
  assert.match(home, /休闲娱乐/)
  assert.match(home, /更多生活/)
  assert.match(home, /href="\/shops\?type=9"[^>]*>轰趴聚会<\/a>/)
  assert.doesNotMatch(home, /美食餐饮/)
  const shops = render(() => h(Categories, { active: 10 }))
  assert.match(shops, /aria-current="true" href="\/shops\?type=10"/)
  assert.match(shops, /酒吧.*轰趴聚会.*美甲美睫.*宠物/)
})
