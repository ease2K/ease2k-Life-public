// 营业状态未知时不能展示旧菜单，已打烊也不应提示网络异常。
export function menuState(open: boolean | null, loading: boolean, failed: boolean, visible: number) {
  if (open === null) return loading ? 'checking' : 'unavailable'
  if (!open) return 'closed'
  if (loading) return 'loading'
  if (failed) return 'failed'
  return visible ? 'ready' : 'empty'
}

// 在当前门店已加载的商品中取分类与关键词交集，不影响购物袋和已选规格。
export function searchMenu<T extends { name: string; description?: string; categoryId: number }>(
  items: T[], category: number | null, keyword: string,
) {
  const words = keyword.trim().toLowerCase().split(/\s+/)
  return items.filter(item => {
    if (category !== null && category !== item.categoryId) return false
    const text = [item.name, item.description].join(' ').toLowerCase()
    return words.every(word => text.includes(word))
  })
}
