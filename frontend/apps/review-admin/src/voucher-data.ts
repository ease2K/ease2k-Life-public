export const voucherRoot = '/platform/review-vouchers'
export const orderStates = ['', '未支付', '已支付', '已核销', '已取消', '退款中', '已退款']

export function campaignPath(type: number, keyword: string, page: number) {
  return voucherRoot + '?' + new URLSearchParams({ type: String(type), keyword: keyword.trim(), page: String(page) })
}

// 按十进制拆分元和分，避免 0.29 等金额经浮点乘法后被截断。
export function cents(value: string) {
  if (!/^\d+(\.\d{1,2})?$/.test(value)) throw new Error('金额请填写到分，最多两位小数')
  const [whole, fraction = ''] = value.split('.')
  const result = Number(whole + fraction.padEnd(2, '0'))
  if (!Number.isSafeInteger(result)) throw new Error('金额超出范围')
  return result
}

export function draft(data: FormData, type: number) {
  const field = (key: string) => String(data.get(key) ?? '').trim()
  const payValue = cents(field('price'))
  const actualValue = cents(field('face'))
  const shopId = Number(field('shop'))
  const title = field('title')
  const rules = field('rules')
  if (!Number.isSafeInteger(shopId) || shopId < 1 || !title || !rules) throw new Error('请确认商铺并填写标题和使用规则')
  if (!actualValue || payValue > actualValue) throw new Error('面值须大于零，售价不能高于面值')
  const validDays = Number(field('validDays') || 30)
  if (!Number.isInteger(validDays) || validDays < 1 || validDays > 3650) throw new Error('使用期限应为 1 至 3650 天')
  const common = { validDays, shopId, title, subTitle: field('subTitle'), rules, type, payValue, actualValue }
  if (type === 0) return common
  const stock = Number(field('stock'))
  const beginTime = field('begin')
  const endTime = field('end')
  if (!Number.isInteger(stock) || stock < 1 || stock > 2147483647) throw new Error('请填写有效的整数库存')
  if (!beginTime || !endTime || beginTime >= endTime) throw new Error('结束时间须晚于开始时间')
  // 直接发送北京时间的本地日期字符串，不按管理员电脑的时区换算。
  const timestamp = (value: string) => value.replace('T', ' ')
  return { ...common, stock, beginTime: timestamp(beginTime), endTime: timestamp(endTime) }
}

// 活动采用左闭右开的北京时间区间，管理列表按刷新时的快照显示。
export function phase(row: { status: number; beginTime?: string; endTime?: string; stock?: number }, now = Date.now()) {
  if (row.status === 2) return '已下架'
  if (row.status === 3) return '已过期'
  if (!row.beginTime || !row.endTime || row.stock == null) return '活动信息不全'
  const parse = (value: string) => Date.parse(value.replace(' ', 'T') + '+08:00')
  if (now < parse(row.beginTime)) return '未开始'
  if (now >= parse(row.endTime)) return '已结束'
  return row.stock > 0 ? '进行中' : '已售罄'
}

export const tradeRoot = '/platform/voucher-orders'

// 保持十进制字符串，避免大于 JS 安全整数的订单号在查流水时被舍入。
export function tradeId(value: string) {
  const id = value.trim().replace(/^#\s*/, '')
  if (/^[1-9]\d{0,18}$/.test(id) && BigInt(id) <= 9223372036854775807n) return id
}

// 退款、核销和补偿有独立查询口径，不沿用交易订单的筛选状态。
export function tradePath(tab: number, page: number, state: number) {
  const path = tradeRoot + (tab === 2 ? '/refunds' : tab === 4 ? '/compensations' : '')
  const filter = tab === 3 ? 3 : tab === 1 ? state : 0
  return path + '?page=' + page + (filter ? '&state=' + filter : '')
}
