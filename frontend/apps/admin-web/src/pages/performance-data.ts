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
