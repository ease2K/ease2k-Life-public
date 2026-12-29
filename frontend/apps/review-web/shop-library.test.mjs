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
  // 叉号独立于详情链接，只移除对应商铺的足迹。
  assert.match(history, /<\/a><button[^>]*aria-label="移除历史 足迹店"[^>]*><svg[^>]*lucide-x\b/)
  assert.doesNotMatch(history, />移除记录</)
  assert.doesNotMatch(history, /取消收藏|favorite-bookmark/)
  for (const suffix of ['', '&view=unknown']) {
    const favorites = render(ShopLibrary, url + suffix)
    // 封面书签在详情链接外，保留可访问名称，不再显示底部文字。
    assert.match(favorites, /<\/a><button[^>]*aria-label="取消收藏 收藏店"[^>]*><svg[^>]*fill="currentColor"/)
    assert.doesNotMatch(favorites, />取消收藏</)
    assert.doesNotMatch(favorites, /清空历史|history-remove|移除历史/)
  }
})

// 模拟空历史、跨页面重新读取偏好及存储受限，搜索设置独立保留。
test('暂停和恢复商铺记录不影响最近搜索，读取失败时停止记录', async (t) => {
  const { server, client, render } = await renderPage(t)
  const { ShopLibrary, visitsPaused, pauseVisits } = await server.ssrLoadModule('/src/components/shop/ShopLibrary.tsx')
  const values = new Map([['review.search.paused', '1']])
  Object.assign(localStorage, {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
  })
  client.setQueryData(['/shop-library/history', {}], { pages: [[]], pageParams: [1] })
  const history = () => render(ShopLibrary, '/profile?tab=library&view=history')
  assert.equal(visitsPaused(), false)
  assert.match(history(), /暂停记录/)
  pauseVisits(true)
  assert.equal(visitsPaused(), true)
  assert.match(history(), /恢复记录/)
  assert.doesNotMatch(render(ShopLibrary, '/profile?tab=library'), /恢复记录/)
  pauseVisits(false)
  assert.equal(visitsPaused(), false)
  assert.deepEqual([...values], [['review.search.paused', '1']])
  localStorage.getItem = () => { throw new Error('blocked') }
  assert.equal(visitsPaused(), true)
})

// 模拟账号在其他设备调整分类后重新进入。按地址恢复分类，历史不套用收藏筛选。
test('已分类、未分类、全部收藏与历史各用独立分页，失效分类回到全部', async (t) => {
  const { server, client, render } = await renderPage(t)
  const { ShopLibrary } = await server.ssrLoadModule('/src/components/shop/ShopLibrary.tsx')
  const groups = ['/shop-library/groups']
  client.setQueryData(groups, [{ id: 8, name: '周末' }, { id: 9, name: '待尝试' }])
  for (const [groupId, name] of [['8', '周末店'], ['0', '散收藏'], ['', '全店'], ['history', '已浏览']]) {
    const history = groupId === 'history'
    const key = [history ? '/shop-library/history' : '/shop-library/favorites', history || !groupId ? {} : { groupId }]
    client.setQueryData(key, {
      pages: [[{ id: 25, name, images: '', groupId: groupId === '8' ? 8 : undefined }]], pageParams: [1],
    })
  }
  const url = '/profile?tab=library&group='
  const selected = render(ShopLibrary, url + '8')
  // 刷新属于列表标题，分类筛选和管理仅在收藏视图出现。
  assert.match(selected, /aria-label="刷新收藏".*role="group" aria-label="按收藏分类筛选"/)
  assert.match(selected, /周末店的收藏分类/)
  assert.match(selected, /value="8" selected="">周末/)
  assert.match(selected, /重命名/)
  assert.match(selected, /删除分类/)
  assert.doesNotMatch(selected, /散收藏|全店/)
  const ungrouped = render(ShopLibrary, url + '0')
  assert.match(ungrouped, /散收藏的收藏分类/)
  assert.doesNotMatch(ungrouped, /删除分类|重命名/)
  const history = render(ShopLibrary, url + '8&view=history')
  assert.match(history, /移除历史 已浏览/)
  assert.doesNotMatch(history, /刷新收藏|新建分类|周末店|收藏分类/)
  client.setQueryData(groups, [])
  const missing = render(ShopLibrary, url + '8')
  assert.match(missing, /取消收藏 全店/)
  assert.match(missing, /新建分类/)
  assert.doesNotMatch(missing, /删除分类|周末店/)
})

// 空分类也能继续管理，提供返回全部收藏的入口。
test('空分类保留管理操作和返回全部收藏入口', async (t) => {
  const { server, client, render } = await renderPage(t)
  const { ShopLibrary } = await server.ssrLoadModule('/src/components/shop/ShopLibrary.tsx')
  client.setQueryData(['/shop-library/groups'], [{ id: 4, name: '旅行' }])
  client.setQueryData(['/shop-library/favorites', { groupId: '4' }], { pages: [[]], pageParams: [1] })
  const html = render(ShopLibrary, '/profile?tab=library&group=4')
  for (const label of ['此分类暂无商铺', '查看全部收藏', '重命名', '删除分类']) assert.ok(html.includes(label), label)
})
