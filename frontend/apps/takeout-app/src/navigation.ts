import { createContext, useContext, useEffect, useRef } from 'react'
import { shopId } from './api/platform'
import { createPageHistory } from './page-history'

export const { pages, subscribe, navigate, goBack, captureNavigation } = createPageHistory(window, shopId)
export const PageActive = createContext(true)
export const PageQuery = createContext(new URLSearchParams())

// 子页覆盖期间停止计时和刷新，回到原页面后使用最新闭包重新加载。
export function useActivePage(start: () => void | (() => void)) {
  const active = useContext(PageActive)
  const latest = useRef(start)
  latest.current = start
  useEffect(() => {
    if (active) return latest.current()
  }, [active])
}
