import assert from 'node:assert/strict'
import test from 'node:test'
import { changePercent, compareReport, customQuery, periodDays, previousPeriod, csv, exportComparison, exportTrend, format, orderStates, rangeError } from './src/analytics/data.ts'

test('榜单不执行外部文本公式且保留逗号、换行、引号和数值', () => {
  assert.equal(csv([[' =3', '\t+4', '@x', '-1', -1, 'a,"b"\n']]), '\uFEFF"\' =3","\'\t+4","\'@x","\'-1",-1,"a,""b""\n"')
})

test('单日导出保留日期和整数分，展示按元格式化', () => {
  assert.equal(exportTrend({ startDate: '2026-01-02', trend: { '00:00': { netFen: 29 } } }),
    '\uFEFF"日期或时段","外卖净营业额（分）"\r\n"2026-01-02 00:00",29')
  assert.equal(format('netFen', 29), '¥0.29')
  assert.deepEqual(orderStates({ orders: 9, completed: 6, canceled: 1 }).map(row => row.amount), [6, 1, 2])
})

test('自定义报表按北京时间跨日，允许截至今天的单日查询', () => {
  const day = '2026-12-27'
  assert.match(rangeError(day, day, new Date('2026-12-26T15:59:59Z')), /不能晚于/)
  assert.equal(rangeError(day, day, new Date('2026-12-26T16:00:00Z')), '')
})

test('含首尾计算闰年跨度，拒绝第 91 天、倒序和无效日期', () => {
  const check = (start, end) => rangeError(start, end, new Date('2024-04-01T00:00:00Z'))
  assert.equal(check('2024-01-01', '2024-03-30'), '')
  assert.match(check('2024-01-01', '2024-03-31'), /90 天/)
  assert.match(check('2024-03-01', '2024-02-29'), /早于开始/)
  assert.match(check('2024-02-30', '2024-03-01'), /有效/)
  assert.match(check('', '2024-03-01'), /有效/)
  assert.match(check('1000-12-31', '1001-01-01'), /1001/)
})

test('指标对比按自然日跨闰日，金额保留整数分，零基数留空且变化率零保留', () => {
  const metrics = { orders: 1, completed: 1, canceled: 0, grossFen: 29, refundFen: 50, netFen: -21 }
  const result = exportComparison('takeout', {
    startDate: '2024-03-01', endDate: '2024-03-02', generatedAt: '2024-03-03T01:02:03',
    metrics, previous: { ...metrics, netFen: 0 }, changes: { orders: 0, netFen: null },
  }).split('\r\n')
  assert.equal(result.length, 7)
  assert.equal(result[1], '"外卖订单","2024-03-01","2024-03-02",1,"2024-02-28","2024-02-29",1,0,0,"2024-03-03 01:02:03"')
  assert.equal(result[6], '"外卖净营业额（分）","2024-03-01","2024-03-02",-21,"2024-02-28","2024-02-29",0,-21,"","2024-03-03 01:02:03"')
})

test('跨年用户对比使用服务端分期去重结果，避免从趋势相加', () => {
  const metrics = { newUsers: 0, activeUsers: 3, buyers: 1, guests: 0, follows: 0 }
  const result = exportComparison('audience', {
    startDate: '2026-01-01', endDate: '2026-01-02', generatedAt: '2026-01-03T00:00:00',
    metrics, previous: { ...metrics, activeUsers: 2 }, changes: { activeUsers: 50 },
    trend: { '2026-01-01': { activeUsers: 2 }, '2026-01-02': { activeUsers: 2 } },
  })
  assert.ok(result.includes('"内容活跃用户","2026-01-01","2026-01-02",3,"2025-12-30","2025-12-31",2,1,50,'))
})

// 两段时间长度不同且不相邻。活跃人数按各段去重值比较，原报表和趋势保持不变。
test('自定义对比按两期汇总计算，导出实际日期和各自生成时间', () => {
  const current = {
    startDate: '2026-04-01', endDate: '2026-04-07', generatedAt: '2026-04-07T18:00:00',
    metrics: { newUsers: 2, activeUsers: 7, buyers: 0, guests: 1, follows: 1 },
    previous: { activeUsers: 5 }, changes: { activeUsers: 40 }, trend: { '2026-04-01': { activeUsers: 3 } },
  }
  const reference = {
    startDate: '2024-02-28', endDate: '2024-03-01', generatedAt: '2026-04-07T17:59:00',
    metrics: { newUsers: 0, activeUsers: 6, buyers: 2, guests: 1, follows: 1 },
    trend: { '2024-02-28': { activeUsers: 4 }, '2024-02-29': { activeUsers: 4 } },
  }
  const report = compareReport('audience', current, reference)
  assert.deepEqual(report.changes, { newUsers: null, activeUsers: 16.67, buyers: -100, guests: 0, follows: 0 })
  assert.equal(report.trend, current.trend)
  assert.equal(current.previous.activeUsers, 5)
  assert.equal(periodDays(report.comparison), 3)
  assert.equal(customQuery(report.comparison), 'range=CUSTOM&startDate=2024-02-28&endDate=2024-03-01')
  const lines = exportComparison('audience', report).split('\r\n')
  assert.match(lines[0], /对比期开始/)
  assert.equal(lines[2], '"内容活跃用户","2026-04-01","2026-04-07",7,"2024-02-28","2024-03-01",6,1,16.67,"2026-04-07 18:00:00","2026-04-07 17:59:00"')
  assert.deepEqual(previousPeriod(current), { start: '2026-03-25', end: '2026-03-31' })
})

// 对齐后端 HALF_UP 舍入，覆盖零基数、负营业额及正负半分位。
test('自定义变化率与服务端保留两位小数的规则一致', () => {
  assert.equal(changePercent(1, 0), null)
  assert.equal(changePercent(33, 32), 3.13)
  assert.equal(changePercent(31, 32), -3.13)
  assert.equal(changePercent(-31, -32), -3.13)
  assert.equal(changePercent(10, -20), -150)
  assert.equal(changePercent(10, 10), 0)
})

// 相同日期和单日对比仍按整数分输出，零值没有变化率。
test('同日对比金额无差额，零基数留空', () => {
  const metrics = { orders: 1, completed: 1, canceled: 0, grossFen: 29, refundFen: 0, netFen: 29 }
  const day = { startDate: '2026-01-01', endDate: '2026-01-01', generatedAt: '2026-01-02T12:00:00', metrics }
  const report = compareReport('takeout', day, day)
  assert.equal(periodDays(report.comparison), 1)
  assert.equal(report.changes.refundFen, null)
  assert.match(exportComparison('takeout', report), /"外卖净营业额（分）","2026-01-01","2026-01-01",29,"2026-01-01","2026-01-01",29,0,0,/)
})
