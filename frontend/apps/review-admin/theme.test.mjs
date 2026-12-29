import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'

const read = path => readFileSync(new URL('../../' + path, import.meta.url), 'utf8')

test('平台管理端的所有栏目共享主题，图表订阅手动和系统主题变化', () => {
  assert.match(read('apps/review-admin/src/main.tsx'), /@life\/shared-theme/)
  assert.doesNotMatch(read('apps/review-admin/src/analytics/analytics.css'), /\.shell:has\(\.analytics\)/)
  assert.match(read('apps/review-admin/src/analytics/Chart.tsx'), /subscribeTheme/)
})

test('平台管理端主题入口同时出现在登录页和工作区', () => {
  const source = read('apps/review-admin/src/main.tsx')
  assert.equal([...source.matchAll(/<ThemePicker\s*\/>/g)].length, 2)
})
