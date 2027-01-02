import assert from 'node:assert/strict'
import test from 'node:test'
import { createPageHistory } from '../apps/takeout-app/src/page-history.ts'
import { linkedShop } from '../apps/takeout-app/src/api/platform.ts'

// 模拟同标签页历史，浏览器回退时会先后触发两种事件，不能重复挂载。
function setup(hash = '') {
  const browser = Object.assign(new EventTarget(), { location: { hash }, scrollY: 120 })
  const entries = [{ hash, state: null }]
  let position = 0
  function move(delta) {
    position += delta
    browser.location.hash = entries[position].hash
    browser.dispatchEvent(new Event('popstate'))
    browser.dispatchEvent(new Event('hashchange'))
  }
  browser.history = {
    get state() { return entries[position].state },
    replaceState(state, _, hash = browser.location.hash) {
      browser.location.hash = hash
      entries[position] = { state, hash }
    },
    pushState(state, _, hash) {
      entries.length = ++position
      this.replaceState(state, _, hash)
    },
    back() { move(-1) },
    forward() { move(1) },
  }
  const router = createPageHistory(browser, '26')
  router.subscribe(() => {})
  return { ...router, browser }
}

test('地址选择返回保留结算页，提交成功后返回菜单不会重进结算', () => {
  const { pages, navigate, goBack, browser } = setup()
  navigate('/pages/checkout/index')
  const checkout = pages()[1]
  navigate('/pages/address/index?select=1')
  assert.equal(pages()[2].query.get('select'), '1')
  goBack()
  assert.equal(pages()[1], checkout)
  assert.equal(checkout.scroll, 120)
  navigate('/pages/orders/detail?id=8', 'replace')
  assert.equal(pages()[1].query.get('id'), '8')
  goBack()
  assert.equal(pages().length, 1)
  assert.equal(pages()[0].path, '/pages/index/index')
  assert.equal(browser.history.state.lifeShop, '26')
})

test('订单列表前进后退保留筛选所在的页面实例，重复事件只触发一次更新', () => {
  const { pages, navigate, goBack, browser, subscribe } = setup('#/pages/orders/index')
  const list = pages()[0]
  let count = 0
  const unsubscribe = subscribe(() => count++)
  navigate('/pages/orders/detail?id=9')
  goBack()
  browser.history.forward()
  assert.equal(count, 3)
  assert.equal(pages()[0], list)
  assert.equal(pages()[1].query.get('id'), '9')
  unsubscribe()
  goBack()
  assert.equal(count, 3)
})

test('直接打开详情使用列表兜底，刷新之前的历史条目不复用当前页面', () => {
  const { pages, goBack, browser } = setup('#/pages/orders/detail?id=3')
  goBack('/pages/orders/index')
  assert.equal(pages()[0].path, '/pages/orders/index')
  browser.history.replaceState({ lifePage: 'old' }, '', '#/pages/index/index')
  browser.dispatchEvent(new Event('popstate'))
  assert.deepEqual(pages().map(p => p.path), ['/pages/index/index'])
})

// 用户在慢请求完成前已进入其他页面，即使又返回相同路径也不能恢复旧提交。
test('异步结算只在导航未变时有效，前进后退和原地替换使旧操作失效', () => {
  const { captureNavigation, navigate, goBack, browser } = setup()
  const checkShop = captureNavigation()
  assert.equal(checkShop(), true)
  navigate('/pages/checkout/index')
  assert.equal(checkShop(), false)
  const submit = captureNavigation()
  goBack()
  assert.equal(submit(), false)
  browser.history.forward()
  assert.equal(submit(), false)
  const retry = captureNavigation()
  navigate('/pages/checkout/index', 'replace')
  assert.equal(retry(), false)
  assert.equal(captureNavigation()(), true)
})

// 模拟直链切店与 Hash 路由并存场景，验证 ?shopId= 可覆盖旧缓存且 Hash 参数优先级更高。
test('点餐门店解析同时支持 Hash 参数与普通查询参数', () => {
  assert.equal(linkedShop({ hash: '#/?shopId=28', search: '' }), '28')
  assert.equal(linkedShop({ hash: '', search: '?shopId=28' }), '28')
  assert.equal(linkedShop({ hash: '#/pages/index/index?shopId=25', search: '?shopId=28' }), '25')
  assert.equal(linkedShop({ hash: '#/pages/checkout/index', search: '?shopId=28' }), '28')
  assert.equal(linkedShop({ hash: '', search: '?life=1.abc' }), '25')
  assert.equal(linkedShop({ hash: '#/pages/orders/detail?id=26', search: '' }), null)
})
