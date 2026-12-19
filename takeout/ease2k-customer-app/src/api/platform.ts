declare const API_BASE_URL: string
export const wechat = process.env.TARO_ENV === 'weapp'

const shopKey = 'life.shop'
const validShop = /^[1-9][0-9]{0,17}$/

function routeQuery() {
  return new URLSearchParams(window.location.hash.split('?')[1])
}

function linkedShop(query = routeQuery()) {
  // 旧版 Life 链接没有门店参数，仅这种单点登录链接固定进入原门店。
  return query.get('shopId') ?? (query.has('life') ? '25' : null)
}

function selectedShop() {
  if (wechat || typeof window === 'undefined') return '25'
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

if (!wechat && typeof window !== 'undefined') {
  // 路由切店时连同购物袋、订单草稿和身份一起初始化，禁止旧页面抢先请求新路由。
  function checkShop(event: Event) {
    const query = routeQuery()
    const target = linkedShop(query) ?? window.history.state?.lifeShop ?? shopId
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

// H5 走同源代理，小程序只能访问构建时配置的 HTTPS 服务。
export function endpoint(path: string) {
  if (!shopId) throw new Error('门店链接无效，请重新选择门店。')
  if (!wechat) return path + (path.includes('?') ? '&' : '?') + 'shopId=' + shopId
  const base = API_BASE_URL.trim().replace(/\/+$/, '')
  // 本地开发者工具可连接同机后端，正式构建要求 HTTPS。
  if (process.env.NODE_ENV === 'development' && !base) return 'http://127.0.0.1:8080' + path
  if (!/^https:\/\/[^/]+/.test(base)) throw new Error('请配置小程序 HTTPS 服务地址')
  return base + path
}
