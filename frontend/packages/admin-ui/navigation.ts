export type Destination = { label: string; path: string; group: string }

// 只在当前会话允许访问的项目中排序，最近访问记录本身不授予权限。
export function destinations(items: Destination[], recent: string[], query: string) {
  const words = query.trim().toLowerCase().split(/\s+/)
  const rank = (item: Destination) => {
    const index = recent.indexOf(item.path)
    return index < 0 ? recent.length : index
  }
  return items.filter(item => {
    const text = (item.group + ' ' + item.label + ' ' + item.path).toLowerCase()
    return words.every(word => text.includes(word))
  }).sort((a, b) => rank(a) - rank(b))
}
