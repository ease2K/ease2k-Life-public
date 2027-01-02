const shopKey = 'life.shop'
const validShop = /^[1-9][0-9]{0,17}$/

export function linkedShop(location: Pick<Location, 'hash' | 'search'> = window.location) {
  const hashQuery = new URLSearchParams(location.hash.split('?')[1])
  const searchQuery = new URLSearchParams(location.search)
  // 优先读取 Hash 路由参数，兼容直接通过 ?shopId= 切店的外部链接；旧版 ?life 固定进入原门店。
  return hashQuery.get('shopId')
    ?? searchQuery.get('shopId')
    ?? (hashQuery.has('life') || searchQuery.has('life') ? '25' : null)
}

function routeQuery() {
  return new URLSearchParams(window.location.hash.split('?')[1])
}

function selectedShop() {
  if (typeof window === 'undefined') return '25'
  let id = linkedShop()
  try {
    const saved: string | null = window.history.state?.lifeShop ?? sessionStorage.getItem(shopKey)
    id ??= saved && validShop.test(saved) ? saved : '25'
    if (validShop.test(id)) sessionStorage.setItem(shopKey, id)
  } catch {
    // 禁用存储时仍可使用链接指定的门店。
    id ??= '25'
  }
  return id && validShop.test(id) ? id : ''
}

export const shopId = selectedShop()

if (typeof window !== 'undefined') {
  // 路由切店时连同购物袋、订单草稿和身份一起初始化，禁止旧页面抢先请求新路由。
  function checkShop(event: Event) {
    const query = routeQuery()
    const target = linkedShop() ?? window.history.state?.lifeShop ?? shopId
    if (target !== shopId || query.has('life') || !shopId) {
      event.stopImmediatePropagation()
      window.location.reload()
    } else if (!window.history.state?.lifeShop) {
      window.history.replaceState({ ...window.history.state, lifeShop: shopId }, '')
    }
  }
  window.addEventListener('popstate', checkShop, true)
  window.addEventListener('hashchange', checkShop, true)
  // 记录没有显式门店参数的入口，支持跨店前进、后退。
  if (shopId) {
    window.history.replaceState({ ...window.history.state, lifeShop: shopId }, '')
  } else {
    // 由菜单页展示错误，清掉无效入口附带的身份参数，刷新也不能落入默认店。
    window.history.replaceState(null, '', '#/pages/index/index?shopId=')
  }
}

// H5 走同源代理，每次请求都携带当前门店。
export function endpoint(path: string) {
  if (!shopId) throw new Error('门店链接无效，请重新选择门店。')
  return path + (path.includes('?') ? '&' : '?') + 'shopId=' + shopId
}

// 同一标签页返回首页，保留两端会话，不转发点餐链接中的身份参数。
export function returnToLife(location: Pick<Location, 'origin' | 'assign'> = window.location) {
  const home = new URL('/', location.origin)
  // 本地开发时点评和点餐分别运行在 5173、5174。
  if (home.port === '5174' && ['localhost', '127.0.0.1'].includes(home.hostname)) home.port = '5173'
  location.assign(home.href)
}
