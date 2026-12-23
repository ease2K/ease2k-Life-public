// 营业状态未知时不能展示旧菜单，已打烊也不应提示网络异常。
export function menuState(open: boolean | null, loading: boolean, failed: boolean, visible: number) {
  if (open === null) return loading ? 'checking' : 'unavailable'
  if (!open) return 'closed'
  if (loading) return 'loading'
  if (failed) return 'failed'
  return visible ? 'ready' : 'empty'
}
