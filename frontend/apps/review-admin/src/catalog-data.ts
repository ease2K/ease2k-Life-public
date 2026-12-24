// 开发代理将 /api 映射到后端 /admin，目录请求保留平台前缀。
export const catalogRoot = '/platform/catalog'

export type Category = { id: number; name: string; sort: number; count: number }
export type Region = { city: string; area: string; count: number }
export type Profile = {
  name: string; typeId: number; images: string; city?: string; area?: string
  address: string; x: number; y: number; avgPrice?: number | null; openHours?: string
}

// 只提交可维护字段，数值零和未填写的均价含义不同。
export function profileValue(data: FormData): Profile {
  const text = (key: string) => String(data.get(key) ?? '').trim()
  return {
    name: text('name'), typeId: Number(text('typeId')), city: text('city'), area: text('area'),
    address: text('address'), x: Number(text('x')), y: Number(text('y')),
    avgPrice: text('avgPrice') ? Number(text('avgPrice')) : null,
    openHours: text('openHours'), images: text('images').split(/[,\n]+/).map(s => s.trim()).filter(Boolean).join(','),
  }
}

// 同名商圈按城市分开，整市调整始终确认全市店数，不使用搜索结果计数。
export function cities(rows: Region[]) {
  const groups = new Map<string, Region[]>()
  for (const row of rows) {
    if (!groups.has(row.city)) groups.set(row.city, [])
    groups.get(row.city)!.push(row)
  }
  return Array.from(groups, ([city, areas]) => ({
    city, areas, count: areas.reduce((n, row) => n + row.count, 0),
  }))
}
