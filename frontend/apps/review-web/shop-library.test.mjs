import assert from 'node:assert/strict'
import test from 'node:test'
import { renderPage } from './render-page.mjs'

// 模拟详情返回、刷新或直接打开个人中心。两个列表同时有缓存时仍按地址展示。
test('浏览历史按地址恢复，旧链接和未知分区默认打开收藏', async (t) => {
  const { server, client, render } = await renderPage(t)
  const { ShopLibrary } = await server.ssrLoadModule('/src/components/shop/ShopLibrary.tsx')
  for (const [path, name] of [['favorites', '收藏店'], ['history', '足迹店']]) {
    client.setQueryData(['/shop-library/' + path, {}], {
      pages: [[{ id: 25, name, images: '' }]], pageParams: [1],
    })
  }
  const url = '/profile?tab=library'
  const history = render(ShopLibrary, url + '&view=history')
  assert.match(history, /移除历史 足迹店/)
  assert.doesNotMatch(history, /取消收藏/)
  for (const suffix of ['', '&view=unknown']) {
    const favorites = render(ShopLibrary, url + suffix)
    assert.match(favorites, /取消收藏 收藏店/)
    assert.doesNotMatch(favorites, /清空历史/)
  }
})
