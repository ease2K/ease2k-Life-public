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

// 与服务端 cityName 规则一致。仅用于预览，提交原始输入，避免重复去掉“市”。
export function targetCity(input: string) {
  const city = input.trim()
  return city.length > 2 && city.endsWith('市') ? city.slice(0, -1).trim() : city
}

// 目标统计来自当前目录快照，提交时仍由服务端锁定源商铺并校验数量。
export function regionPreview(rows: Region[], source: Region, wholeCity: boolean, cityInput: string, areaInput: string) {
  const city = targetCity(cityInput)
  const area = wholeCity ? '' : areaInput.trim()
  if (!city || (!wholeCity && !area)) return
  if (city === source.city && (wholeCity || area === source.area)) return
  const existing = rows.reduce((n, row) =>
    row.city === city && (wholeCity || row.area === area) ? n + row.count : n, 0)
  return { city, area, existing, total: existing + source.count }
}
