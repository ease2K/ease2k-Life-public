import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'

const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8')
const theme = read('packages/shared-theme/tokens.css')

test('公开三端共用系统主题并记住页面模式', () => {
  for (const [app, entry, style] of [
    ['merchant-web', 'main.tsx', 'styles/main.css'],
    ['review-web', 'App.tsx', 'styles/main.css'],
    ['takeout-app', 'app.tsx', 'styles/customer.css'],
  ]) {
    const base = 'apps/' + app + '/src/'
    assert.match(read(base + entry), /import ['"]@life\/shared-theme['"]/, app)
    assert.doesNotMatch(read(base + style), /\bcolor-scheme\s*:\s*light\s*[;}]/, app)
  }
})

// 按 sRGB 相对亮度验证常用文字组合，避免把浅色链接色误用作白字按钮底色。
function luminance(hex) {
  const rgb = hex.length === 3 ? [...hex].map(c => c + c) : hex.match(/../g)
  const [r, g, b] = rgb.map(channel => {
    const v = parseInt(channel, 16) / 255
    return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

test('暗色画布为纯黑，正文、状态文字和实心按钮对比度至少为 4.5', () => {
  const [light, dark] = theme.split(':root[data-theme="dark"] {')
  const tokens = css => Object.fromEntries([...css.matchAll(/--life-([a-z-]+):\s*#([a-f0-9]+);/gi)]
    .map(([, name, hex]) => [name, luminance(hex)]))
  const colors = { ...tokens(light), ...tokens(dark), white: 1 }
  assert.equal(tokens(dark).canvas, 0)
  function check(text, background) {
    assert.ok((colors[text] + 0.05) / (colors[background] + 0.05) >= 4.5, text + ' / ' + background)
  }
  for (const text of ['ink', 'muted', 'primary', 'primary-hover']) {
    for (const bg of ['canvas', 'surface', 'subtle', 'selected']) check(text, bg)
  }
  for (const status of ['success', 'danger', 'warning', 'purple']) check(status, status + '-soft')
  check('white', 'fill')
  check('white', 'fill-hover')
})

test('手动主题优先于系统，恢复自动后重新响应系统变化', async (t) => {
  // 模拟深色系统、已保存的浅色偏好和另一个标签页的更改。
  const system = Object.assign(new EventTarget(), { matches: true })
  const browser = Object.assign(new EventTarget(), { matchMedia: () => system })
  const root = { dataset: {} }
  const bar = {}
  let saved = 'light'
  const storage = { getItem: () => saved, setItem: (_, value) => { saved = value } }
  const env = { window: browser, document: { documentElement: root, querySelector: () => bar }, localStorage: storage }
  for (const [name, value] of Object.entries(env)) {
    const old = Object.getOwnPropertyDescriptor(globalThis, name)
    Object.defineProperty(globalThis, name, { configurable: true, value })
    t.after(() => old ? Object.defineProperty(globalThis, name, old) : Reflect.deleteProperty(globalThis, name))
  }
  const { getMode, themeButton, subscribeTheme } = await import('../packages/shared-theme/mode.ts')
  const cycle = () => themeButton(getMode()).onClick({ currentTarget: {} })
  assert.equal(root.dataset.theme, 'light')
  const seen = []
  const stop = subscribeTheme(() => seen.push(root.dataset.theme))
  cycle()
  assert.equal(saved, 'dark')
  assert.equal(bar.content, '#000000')
  system.matches = false
  system.dispatchEvent(new Event('change'))
  assert.equal(root.dataset.theme, 'dark')
  cycle()
  assert.equal(root.dataset.theme, 'light')
  system.matches = true
  system.dispatchEvent(new Event('change'))
  assert.deepEqual(seen, ['dark', 'light', 'dark'])
  cycle()
  assert.equal(getMode(), 'light')
  assert.equal(root.dataset.theme, 'light')
  stop()
  saved = 'dark'
  browser.dispatchEvent(Object.assign(new Event('storage'), { key: 'life.theme' }))
  assert.equal(getMode(), 'dark')
  assert.equal(root.dataset.theme, 'dark')
  assert.equal(seen.length, 4)
})

// 锁定单选框的文字留白和箭头位置，列表框与强制颜色模式沿用系统外观。
test('共享主题统一单选下拉箭头间距', () => {
  const rule = theme.match(/@media\s*\(forced-colors: none\)\s*\{\s*:root select:not\(\[multiple\]\):not\(\[size\]\)\s*\{([^}]+)\}/)?.[1]
  assert.ok(rule)
  assert.match(rule, /appearance: none;/)
  assert.match(rule, /padding-right: 38px;/)
  assert.match(rule, /background-position: right 19px center, right 14px center;/)
})
