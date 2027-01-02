// 校验工作区工程卫生：禁止跨 App 相对路径互引、核心依赖版本一致且共享包具备独立类型检查配置。
import test from 'node:test'
import assert from 'node:assert/strict'
import { readdirSync, readFileSync, statSync, existsSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(fileURLToPath(new URL('..', import.meta.url)))
const appsDir = join(root, 'apps')
const packagesDir = join(root, 'packages')
const crossAppImport = /\.\.\/\.\.\/(?:merchant-web|review-web|review-admin|takeout-app|rider-app)\b/

function walk(dir, files = []) {
  for (const entry of readdirSync(dir)) {
    if (entry === 'node_modules' || entry === 'dist') continue
    const full = join(dir, entry)
    const stat = statSync(full)
    if (stat.isDirectory()) walk(full, files)
    else if (/\.(?:ts|tsx|js|jsx|mjs|cjs)$/.test(entry)) files.push(full)
  }
  return files
}

test('各前端应用源码禁止跨 App 相对路径互引', () => {
  const violations = []
  for (const app of readdirSync(appsDir)) {
    const src = join(appsDir, app, 'src')
    if (!existsSync(src)) continue
    for (const file of walk(src)) {
      const content = readFileSync(file, 'utf-8')
      if (crossAppImport.test(content)) violations.push(file.slice(root.length + 1))
    }
  }
  assert.deepEqual(violations, [])
})

test('各前端应用核心框架与构建依赖版本保持统一', () => {
  const apps = readdirSync(appsDir).filter((name) => existsSync(join(appsDir, name, 'package.json')))
  const checkedKeys = ['react', 'react-dom', 'vite', '@vitejs/plugin-react', 'typescript', 'lucide-react']
  for (const key of checkedKeys) {
    const versions = new Map()
    for (const app of apps) {
      const pkg = JSON.parse(readFileSync(join(appsDir, app, 'package.json'), 'utf-8'))
      const ver = pkg.dependencies?.[key] ?? pkg.devDependencies?.[key]
      if (ver) versions.set(app, ver)
    }
    const unique = new Set(versions.values())
    assert.equal(unique.size, 1, `依赖 ${key} 版本分裂：${JSON.stringify(Object.fromEntries(versions))}`)
  }
})

test('所有共享包均具备独立 tsconfig.json', () => {
  for (const pkg of readdirSync(packagesDir)) {
    const pkgDir = join(packagesDir, pkg)
    if (!statSync(pkgDir).isDirectory()) continue
    assert.ok(existsSync(join(pkgDir, 'tsconfig.json')), `共享包 ${pkg} 缺少 tsconfig.json`)
  }
})
