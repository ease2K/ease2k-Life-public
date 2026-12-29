// 四端使用不同版本的 React，主题状态独立于组件，图表也能订阅实际配色。
const key = 'life.theme'
const system = window.matchMedia('(prefers-color-scheme: dark)')
const listeners = new Set<() => void>()
const modes = { auto: '自动', light: '浅色', dark: '暗色' }
type Mode = keyof typeof modes

function readMode(): Mode {
  try {
    const value = localStorage.getItem(key)
    if (value === 'dark' || value === 'light') return value
  } catch {
    // 隐私模式可能禁用存储，仍允许本次页面切换。
  }
  return 'auto'
}

let mode = readMode()
export const getMode = () => mode
export const getScheme = () => mode === 'auto' ? (system.matches ? 'dark' : 'light') : mode

export function subscribeTheme(listener: () => void) {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

function apply() {
  const scheme = getScheme()
  document.documentElement.dataset.theme = scheme
  // 浏览器顶栏与页面同步，手动模式优先于系统偏好。
  const bar = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
  if (bar) bar.content = scheme === 'dark' ? '#000000' : '#2563eb'
  listeners.forEach(listener => listener())
}

const next = { auto: 'light', light: 'dark', dark: 'auto' } as const
let switching: ViewTransition | undefined

// 连点时按最后一次选择更新，旧动画结束时不能清除新动画的起点。
function cycleTheme(event: { currentTarget: HTMLButtonElement }) {
  mode = next[mode]
  try {
    localStorage.setItem(key, mode)
  } catch {
    // 保存失败不影响当前页面。
  }
  const root = document.documentElement
  switching?.skipTransition()
  if (!document.startViewTransition || root.dataset.theme === getScheme() ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    apply()
    return
  }

  const rect = event.currentTarget.getBoundingClientRect()
  root.style.setProperty('--life-origin', `${rect.left + rect.width / 2}px ${rect.top + rect.height / 2}px`)
  root.dataset.switching = 'theme'
  const transition = document.startViewTransition(apply)
  switching = transition
  // 浏览器在连点或页面不可见时可能跳过快照，更新回调仍会执行。
  transition.ready.catch(() => {})
  transition.finished.finally(() => {
    if (switching !== transition) return
    switching = undefined
    delete root.dataset.switching
    root.style.removeProperty('--life-origin')
  })
}

// 图标与个人站一致，提示同时说明当前状态和下一次点击的结果。
export function themeButton(current: Mode) {
  const label = `当前为${modes[current]}主题，切换到${modes[next[current]]}主题`
  return {
    type: 'button' as const, className: 'life-theme', 'data-mode': current,
    title: label, 'aria-label': label, onClick: cycleTheme,
  }
}

system.addEventListener('change', () => {
  if (mode === 'auto') apply()
})
window.addEventListener('storage', event => {
  if (event.key === key || event.key === null) {
    mode = readMode()
    apply()
  }
})
apply()
