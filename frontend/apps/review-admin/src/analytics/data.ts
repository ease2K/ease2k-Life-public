export type Row = { label: string; amount: number }
export type Values = Record<string, number>
export type Report = {
  minutes?: number; completion?: number; averageFen?: number; verifyRate?: number; paymentRate?: number; hours: Row[]
  snapshot: Values; areas: Row[]; regions: Row[]; approval?: number
  startDate: string; endDate: string; generatedAt: string
  metrics: Values; previous: Values; changes: Record<string, number | null>
  trend: Record<string, Values>; categories: Row[]; top: Row[]
}
export const labels: Record<string, string> = {
  likes: '新增仍在点赞', reported: '收到举报', resolved: '已处理举报', hidden: '隐藏操作',
  liked: '笔记点赞数', discussed: '笔记评论数', shopPosts: '商铺相关笔记', shopComments: '商铺相关评论',
  created: '到店券下单', paid: '支付量', verifiedFen: '核销金额', returned: '退款完成量', returnedFen: '退款完成额',
  regular: '普通券支付量', flash: '秒杀券支付量',
  applied: '外卖开通申请', rejected: '外卖审核驳回', registered: '累计注册', follows: '新增仍在关注',
  buyers: '交易用户', guests: '未绑定外卖顾客', activeUsers: '内容活跃用户', reviews: '当前点评数', score: '当前评分',
  newUsers: '新增用户', approved: '外卖审核通过', orders: '外卖订单', netFen: '外卖净营业额',
  paidFen: '到店券支付额', verified: '到店券核销量', blogs: '新增笔记', comments: '新增评论',
  completed: '已完成', canceled: '已取消', grossFen: '外卖营业额', refundFen: '外卖退款额',
}
export const cards: Record<string, string[]> = {
  content: ['blogs', 'comments', 'likes', 'follows', 'reported', 'resolved', 'hidden'],
  takeout: ['orders', 'completed', 'canceled', 'grossFen', 'refundFen', 'netFen'],
  vouchers: ['created', 'paid', 'paidFen', 'verified', 'verifiedFen', 'returned', 'returnedFen'],
  audience: ['newUsers', 'activeUsers', 'buyers', 'guests', 'follows'],
  merchants: ['applied', 'approved', 'rejected'],
  overview: ['newUsers', 'approved', 'orders', 'netFen', 'paidFen', 'verified', 'blogs', 'comments'],
}
export const ranges = { TODAY: '今日', YESTERDAY: '昨日', LAST_7_DAYS: '近 7 日', LAST_30_DAYS: '近 30 日', CUSTOM: '自定义' }
// 日期输入按 UTC 零点计算自然日差，避免浏览器本地夏令时影响跨度。
export function rangeError(start: string, end: string, now = new Date()) {
  const valid = (date: string) => /^\d{4}-\d{2}-\d{2}$/.test(date) && Number.isFinite(Date.parse(date))
    && new Date(date).toISOString().slice(0, 10) === date
  if (!valid(start) || !valid(end)) return '请选择有效的开始和结束日期'
  if (start < '1001-01-01') return '开始日期不能早于 1001 年 1 月 1 日'
  if (end < start) return '结束日期不能早于开始日期'
  const today = now.toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })
  if (end > today) return '结束日期不能晚于今天（北京时间）'
  if (Date.parse(end) - Date.parse(start) >= 90 * 86400000) return '包含起止日期在内最多可选 90 天'
  return ''
}

export function format(key: string, value: number) {
  return key.endsWith('Fen') ? '¥' + (value / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2 }) : value.toLocaleString('zh-CN')
}
export function orderStates(m: Values) {
  return [{ label: '已完成', amount: m.completed }, { label: '已取消', amount: m.canceled },
    { label: '其他', amount: m.orders - m.completed - m.canceled }]
}

// Excel 会忽略部分前导空白。仅对外部文本防公式注入，数值仍可用于求和。
export function csv(rows: (string | number)[][]) {
  return '\uFEFF' + rows.map(row => row.map(value => {
    if (typeof value === 'number') return String(value)
    const prefix = /^[\s\u0000-\u001f]*[=+@-]/u.test(value) ? "'" : ''
    return '"' + prefix + value.replaceAll('"', '""') + '"'
  }).join(',')).join('\r\n')
}

export function exportTrend(data: Report) {
  const fields = Object.keys(Object.values(data.trend)[0] ?? data.metrics)
  return csv([
    ['日期或时段', ...fields.map(key => labels[key] + (key.endsWith('Fen') ? '（分）' : ''))],
    ...Object.entries(data.trend).map(([time, point]) => [
      time.includes(':') ? data.startDate + ' ' + time : time, ...fields.map(key => point[key]),
    ]),
  ])
}

export function download(name: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }))
  const a = document.createElement('a')
  a.download = name + '.csv'
  a.href = url
  a.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export type Period = { start: string; end: string }

export function customQuery(period: Period) {
  return 'range=CUSTOM&startDate=' + period.start + '&endDate=' + period.end
}

export function periodDays(period: Period) {
  return (Date.parse(period.end) - Date.parse(period.start)) / 86400000 + 1
}

// 默认对比期紧邻本期。按自然日推算，单日、跨年和闰日使用同一规则。
export function previousPeriod(report: Report): Period {
  const start = Date.parse(report.startDate)
  const end = Date.parse(report.endDate)
  const day = 86400000
  return {
    start: new Date(start - (end - start + day)).toISOString().slice(0, 10),
    end: new Date(start - day).toISOString().slice(0, 10),
  }
}

// 指标均为整数或整数分。按服务端 HALF_UP 规则舍入百分数，负数半分位也远离零。
export function changePercent(current: number, base: number) {
  if (base === 0) return null
  const scaled = (BigInt(current) - BigInt(base)) * 10000n
  const denominator = BigInt(Math.abs(base))
  const magnitude = ((scaled < 0n ? -scaled : scaled) + denominator / 2n) / denominator
  return Number((scaled < 0n) !== (base < 0) ? -magnitude : magnitude) / 100
}

// 比较区间使用独立汇总，不累加每日活跃用户。默认上期保留服务端对今日的同一时刻截断。
export function compareReport(section: string, current: Report, reference: Report) {
  const changes: Report['changes'] = {}
  for (const key of cards[section]) {
    changes[key] = changePercent(current.metrics[key], reference.metrics[key])
  }
  return { ...current, previous: reference.metrics, changes,
    comparison: { start: reference.startDate, end: reference.endDate, generatedAt: reference.generatedAt } }
}

export type ComparedReport = Report & { comparison?: Period & { generatedAt: string } }

export function exportComparison(section: string, data: ComparedReport) {
  const prior = data.comparison ?? previousPeriod(data)
  const label = data.comparison ? '对比期' : '上期'
  return csv([
    ['指标', '本期开始', '本期结束', '本期值', label + '开始', label + '结束', label + '值', '差额', '变化率（%）',
      ...(data.comparison ? ['本期生成时间（北京时间）', '对比期生成时间（北京时间）'] : ['生成时间（北京时间）'])],
    ...cards[section].map(key => [
      labels[key] + (key.endsWith('Fen') ? '（分）' : ''),
      data.startDate, data.endDate, data.metrics[key], prior.start, prior.end, data.previous[key],
      data.metrics[key] - data.previous[key], data.changes[key] ?? '', data.generatedAt.replace('T', ' '),
      ...(data.comparison ? [data.comparison.generatedAt.replace('T', ' ')] : []),
    ]),
  ])
}
