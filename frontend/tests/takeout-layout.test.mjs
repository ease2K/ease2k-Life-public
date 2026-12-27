import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import test from 'node:test'

const app = new URL('../apps/takeout-app/', import.meta.url)
const { parse } = createRequire(new URL('package.json', app))('postcss')
const css = parse(readFileSync(new URL('src/styles/customer.css', app), 'utf8'))

// 仅检查公共规则，避免窄屏下的覆盖值掩盖桌面端回归。
function declarations(selector) {
  const rules = css.nodes.filter(node => node.type === 'rule' && node.selectors.includes(selector))
  return Object.fromEntries(rules.flatMap(rule => rule.nodes.map(node => [node.prop, node.value])))
}

test('全宽路由层覆盖 Taro 后注入的白底，五个限宽页面共用同一画布', () => {
  const page = declarations('.order-page')
  assert.equal(declarations('body .taro_router > .taro_page')['background-color'], 'var(--paper)')
  assert.equal(page.background, 'var(--paper)')
  assert.equal(page['min-height'], '100vh')
  assert.equal(page['max-width'], '1040px')
  assert.equal(declarations('.shell')['margin-inline'], 'auto')
  for (const route of ['orders/index', 'orders/detail', 'address/index', 'checkout/index', 'changes/index']) {
    const source = readFileSync(new URL(`src/pages/${route}.tsx`, app), 'utf8')
    assert.match(source, /className="shell order-page\b/, route)
  }
})

test('搜索、清除和表单单行输入框按实际高度垂直居中', () => {
  for (const selector of ['.menu-search taro-input-core', '.order-field taro-input-core', '.menu-search .control']) {
    const styles = declarations(selector)
    assert.equal(styles.display, 'flex', selector)
    assert.equal(styles['align-items'], 'center', selector)
  }
})
