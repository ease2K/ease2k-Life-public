import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'

const Views = createContext<Map<string, unknown> | null>(null)

// 仅保存在当前登录界面的内存中，登出、刷新或切换账号即清空。
export function ViewState({ children }: { children: ReactNode }) {
  const [values] = useState(() => new Map<string, unknown>())
  return <Views.Provider value={values}>{children}</Views.Provider>
}

// 用于按路由重新挂载的列表。未传入键的临时视图不恢复历史筛选。
export function useViewState<T>(key: string | undefined, initial: T) {
  const views = useContext(Views)
  const [value, setValue] = useState<T>(() => key && views?.has(key) ? views.get(key) as T : initial)
  useEffect(() => { if (key) views?.set(key, value) }, [key, views, value])
  return [value, setValue] as const
}
