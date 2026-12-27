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

test('React 根节点覆盖全宽背景，五个限宽页面共用同一画布', () => {
  const page = declarations('.order-page')
  assert.equal(declarations('#app')['background-color'], 'var(--paper)')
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
  for (const selector of ['.menu-search input', '.order-field input']) {
    assert.equal(declarations(selector)['line-height'], 'normal')
  }
  for (const selector of ['.menu-search', '.menu-search .control']) {
    const styles = declarations(selector)
    assert.equal(styles.display, 'flex', selector)
    assert.equal(styles['align-items'], 'center', selector)
  }
})

test('订单评价、退款和申诉在高度受限时使用原生多行输入，避免循环测量阻塞返回', () => {
  for (const component of ['OrderFeedback', 'RefundPanel']) {
    const source = readFileSync(new URL(`src/components/${component}.tsx`, app), 'utf8')
    assert.doesNotMatch(source, /\bTextarea\b/, component)
    assert.match(source, /<textarea\b[^>]*maxLength=\{300\}/, component)
  }
})
