export type Totals = { orders: number; completed: number; turnover: number }

// 先按分汇总金额，再用全平台的完成单量计算客单价。
export function summarize(rows: Totals[]): Totals {
  const totals = { orders: 0, completed: 0, turnover: 0 }
  let cents = 0
  for (const row of rows) {
    totals.orders += row.orders
    totals.completed += row.completed
    cents += Math.round(row.turnover * 100)
  }
  return { ...totals, turnover: cents / 100 }
}

// 分母为零时没有可比较的比率，避免把无单误读为全部未完成。
export function percent(value: number, total: number) {
  return total ? (100 * value / total).toFixed(1) + '%' : '—'
}

// 商家经营日按北京时间划分，按 UTC 日期运算避免浏览器时区及夏令时影响。
export function period(days: number, now = new Date()) {
  const end = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(now)
  const start = new Date(end)
  start.setUTCDate(start.getUTCDate() - days + 1)
  return { begin: start.toISOString().slice(0, 10), end }
}

export function rangeError({ begin, end }: { begin: string; end: string }) {
  const span = (Date.parse(end) - Date.parse(begin)) / 86400000
  if (!Number.isFinite(span)) return '请选择完整的日期范围。'
  if (span < 0) return '结束日期不能早于开始日期。'
  return span >= 366 ? '含起止日期最多可查询 366 天。' : ''
}

// 缺失值保留断点，避免连线暗示这一天有数据。
export function trendPath(values: number[], count: number, peak: number) {
  let connected = false
  return Array.from({ length: count }, (_, index) => {
    const value = values[index]
    if (!Number.isFinite(value)) {
      connected = false
      return ''
    }
    const command = connected ? 'L' : 'M'
    connected = true
    return command + (count === 1 ? 50 : index * 100 / (count - 1)) + ' ' + (100 - value * 100 / peak)
  }).join(' ')
}
