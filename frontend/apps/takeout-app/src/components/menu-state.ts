import type { Signal } from '@preact/signals-react'
import type { MenuItem } from './menu'
import type { addItem as addCartItem } from './order-state'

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

// 关键词变化时才重新匹配整店，切换分类直接复用按原顺序分好的商品。
export function groupMenuMatches<T extends { name: string; description?: string; categoryId: number }>(
  items: T[], keyword: string,
) {
  const all = keyword.trim() ? searchMenu(items, null, keyword) : items
  const groups = new Map<number, T[]>()
  for (const item of all) {
    const group = groups.get(item.categoryId)
    if (group) group.push(item)
    else groups.set(item.categoryId, [item])
  }
  return { all, groups }
}

// 提交详情页当前选中的商品、口味和饮品。
export async function addMenuSelection(
  selectedItem: Signal<MenuItem | null>,
  selectedOptions: Signal<string[]>,
  selectedDrinks: Signal<string[]>,
  addItem: typeof addCartItem,
) {
  const item = selectedItem.value
  if (!item) return
  // 每次打开详情或改选规格都会创建新数组，引用也能区分同一商品的两次打开。
  const options = selectedOptions.value
  const drinks = selectedDrinks.value
  const added = await addItem(
    item,
    item.flavors.map((group, index) => ({
      groupId: group.id,
      value: options[index],
    })),
    drinks,
  )
  if (added && selectedItem.value === item && selectedOptions.value === options && selectedDrinks.value === drinks) {
    selectedItem.value = null
  }
}
