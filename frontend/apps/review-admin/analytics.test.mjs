import assert from 'node:assert/strict'
import test from 'node:test'
import { csv, exportTrend, format, orderStates, rangeError } from './src/analytics/data.ts'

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
