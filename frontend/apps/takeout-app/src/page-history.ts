const menuPath = '/pages/index/index'

// 哈希保留原有点餐链接，历史记录只存门店和页面标识，不保存订单数据或登录凭证。
export function createPageHistory(browser: Window, shopId: string) {
  const { history, location } = browser
  let sequence = 0
  function page(hash: string) {
    const [path, query] = hash.slice(1).split('?')
    const id = performance.timeOrigin + '-' + ++sequence
    return { id, path: path || menuPath, query: new URLSearchParams(query), scroll: 0 }
  }

  const first = page(location.hash)
  let stack = [first]
  history.scrollRestoration = 'manual'
  history.replaceState({ ...history.state, lifeShop: shopId, lifePage: first.id }, '')

  const listeners = new Set<() => void>()
  function update(next: typeof stack) {
    stack = next
    for (const listener of listeners) listener()
  }

  function navigate(url: string, mode: 'push' | 'replace' | 'reset' = 'push') {
    const target = page('#' + url)
    const parents = mode === 'reset' ? [] : mode === 'replace' ? stack.slice(0, -1) : stack
    const state = { lifeShop: shopId, lifePage: target.id, lifeParent: parents[parents.length - 1]?.id }
    if (mode === 'push') {
      stack[stack.length - 1].scroll = browser.scrollY
      history.pushState(state, '', '#' + url)
    } else {
      history.replaceState(state, '', '#' + url)
    }
    update([...parents, target])
  }

  function goBack(fallback = menuPath) {
    // 直接打开详情时不退出点餐站，回到对应的列表。
    if (stack.length > 1) history.back()
    else navigate(fallback, 'reset')
  }

  function restore() {
    const state = history.state
    const index = stack.findIndex(entry => entry.id === state?.lifePage)
    if (index === stack.length - 1) return
    if (index >= 0) return update(stack.slice(0, index + 1))

    // 前进时只复用仍在内存里的父页面。刷新前的旧条目不能成为当前页的子页。
    const parent = stack.findIndex(entry => entry.id === state?.lifeParent)
    const target = page(location.hash)
    if (state?.lifePage) target.id = state.lifePage
    else history.replaceState({ ...state, lifeShop: shopId, lifePage: target.id }, '')
    update([...stack.slice(0, parent + 1), target])
  }

  function subscribe(listener: () => void) {
    listeners.add(listener)
    browser.addEventListener('popstate', restore)
    browser.addEventListener('hashchange', restore)
    return () => {
      listeners.delete(listener)
      if (!listeners.size) {
        browser.removeEventListener('popstate', restore)
        browser.removeEventListener('hashchange', restore)
      }
    }
  }
  // 导航总会替换页面栈。即使回到同一路径，离开前启动的异步操作也已过期。
  function captureNavigation() {
    const start = stack
    return () => stack === start
  }

  return { pages: () => stack, subscribe, navigate, goBack, captureNavigation }
}
