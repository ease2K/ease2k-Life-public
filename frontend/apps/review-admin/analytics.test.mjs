import assert from 'node:assert/strict'
import test from 'node:test'
import { csv, exportTrend, format, orderStates } from './src/analytics/data.ts'

test('榜单不执行外部文本公式且保留逗号、换行、引号和数值', () => {
  assert.equal(csv([[' =3', '\t+4', '@x', '-1', -1, 'a,"b"\n']]), '\uFEFF"\' =3","\'\t+4","\'@x","\'-1",-1,"a,""b""\n"')
})

test('单日导出保留日期和整数分，展示按元格式化', () => {
  assert.equal(exportTrend({ startDate: '2026-01-02', trend: { '00:00': { netFen: 29 } } }),
    '\uFEFF"日期或时段","外卖净营业额（分）"\r\n"2026-01-02 00:00",29')
  assert.equal(format('netFen', 29), '¥0.29')
  assert.deepEqual(orderStates({ orders: 9, completed: 6, canceled: 1 }).map(row => row.amount), [6, 1, 2])
})
