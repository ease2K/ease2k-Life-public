import { period, rangeError, trendPath } from '../../utils/performance-data'
import { Ranking } from '../../components/common/Ranking'
import { useCallback, useState } from 'react'
import type { FormEvent } from 'react'
import { Download, Search } from 'lucide-react'
import { api, exportReport } from '../../api'
import { Highlights } from '../platform/PerformancePage'
import { Empty, ErrorNotice, Field, Table, money, useOperation, useResource } from '../../components/common/ui'

type Data = Record<string, string | number | string[] | undefined>
type Range = { begin: string; end: string }
type Series = { key: string; label: string }
type Report = {
  path: 'turnoverStatistics' | 'ordersStatistics' | 'userStatistics' | 'top10'
  title: string
  key: string
  displayKey?: string
  heading: string
  series: Series[]
  currency?: boolean
  totals?: Series[]
}

const reports: Report[] = [
  { path: 'turnoverStatistics', title: '营业额统计', key: 'dateList', heading: '日期', series: [{ key: 'turnoverList', label: '营业额' }], currency: true },
  { path: 'userStatistics', title: '用户统计', key: 'dateList', heading: '日期', series: [{ key: 'totalUserList', label: '总用户' }, { key: 'newUserList', label: '新增用户' }] },
  {
    path: 'ordersStatistics', title: '订单统计', key: 'dateList', heading: '日期',
    series: [{ key: 'orderCountList', label: '全部订单' }, { key: 'validOrderCountList', label: '有效订单' }],
    totals: [{ key: 'totalOrderCount', label: '订单总数' }, { key: 'validOrderCount', label: '有效订单' }, { key: 'orderCompletionRate', label: '完成率' }],
  },
  { path: 'top10', title: '销量前十', key: 'nameList', displayKey: 'itemLabels', heading: '商品', series: [{ key: 'numberList', label: '销量' }] },
]

export default function Reports() {
  const [range, setRange] = useState(() => period(7))
  const [draft, setDraft] = useState(range)
  const [error, setError] = useState('')
  const download = useOperation()
  // 汇总与图表共用同一批请求，切换日期时等待营业额与订单都加载完成。
  const revenue = useReport('turnoverStatistics', range)
  const orders = useReport('ordersStatistics', range)
  const users = useReport('userStatistics', range)
  const sales = useReport('top10', range)
  const resources = { turnoverStatistics: revenue, ordersStatistics: orders, userStatistics: users, top10: sales }

  function applyRange(next: Range) {
    const message = rangeError(next)
    if (message) {
      setError(message)
      return
    }
    setError('')
    setDraft(next)
    setRange(next)
  }

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    applyRange(draft)
  }

  return (
    <div className="reports">
      <section className="panel">
        <div className="toolbar">
          <form className="filters" onSubmit={search}>
            <Field label="开始日期"><input type="date" value={draft.begin} required onChange={(event) => setDraft({ ...draft, begin: event.target.value })} /></Field>
            <Field label="结束日期"><input type="date" value={draft.end} required onChange={(event) => setDraft({ ...draft, end: event.target.value })} /></Field>
            <button className="button"><Search size={16} />查询</button>
            {[1, 7, 30].map(days => {
              const preset = period(days)
              return <button key={days} type="button" className="text-button"
                aria-pressed={preset.begin === range.begin && preset.end === range.end}
                onClick={() => applyRange(preset)}>{days === 1 ? '今天' : '近 ' + days + ' 天'}</button>
            })}
          </form>
          <button className="button primary" onClick={() => { void download.run(() => exportReport(range)) }} disabled={download.busy}><Download size={16} />{download.busy ? '正在导出…' : '导出运营报表'}</button>
        </div>
        <p className="muted report-period">
          <span>报表与导出范围（北京时间）</span>
          <span>{range.begin} 至 {range.end}</span>
          {(draft.begin !== range.begin || draft.end !== range.end) && <strong>新日期尚未查询</strong>}
        </p>
        <ErrorNotice message={error || download.error} />
      </section>
      {revenue.data && orders.data && <section className="panel overview">
        <div className="section-heading"><h2>本店经营概览</h2></div>
        {Number(orders.data.totalOrderCount) === 0 && <Empty text="所选日期内暂无订单" />}
        <Highlights totals={{
          turnover: split(revenue.data.turnoverList).reduce((sum, day) => sum + Math.round(Number(day) * 100), 0) / 100,
          orders: Number(orders.data.totalOrderCount),
          completed: Number(orders.data.validOrderCount),
        }} />
      </section>}
      <div className="report-grid">
        {reports.map((report) => <ReportPanel key={report.path + range.begin + range.end} report={report} resource={resources[report.path]} />)}
      </div>
    </div>
  )
}

function split(value: Data[string]) {
  if (Array.isArray(value)) return value
  return value == null || value === '' ? [] : String(value).split(',')
}

function useReport(path: Report['path'], range: Range) {
  const { begin, end } = range
  const load = useCallback((signal: AbortSignal) => api<Data>(`/report/${path}`, { query: { begin, end }, signal }), [path, begin, end])
  return useResource(load)
}

function ReportPanel({ report, resource }: { report: Report; resource: ReturnType<typeof useReport> }) {
  const [selected, select] = useState<number>()
  const data = resource.data
  const displayLabels = report.displayKey ? data?.[report.displayKey] : undefined
  const labels = split(displayLabels ?? data?.[report.key])
  const values = report.series.map(({ key }) => split(data?.[key]).map((value) => value.trim() === '' ? NaN : Number(value)))
  const rangeMax = values.reduce((max, series) => series.reduce((current, value) => Number.isFinite(value) ? Math.max(current, value) : current, max), 1)

  const active = Math.min(selected ?? labels.length - 1, labels.length - 1)
  const x = (index: number) => labels.length === 1 ? 50 : index * 100 / (labels.length - 1)

  function format(value?: number) {
    if (value == null || !Number.isFinite(value)) return '—'
    return report.currency ? money(value) : value.toLocaleString('zh-CN')
  }

  return (
    <section className="panel overview">
      <div className="section-heading"><h2>{report.title}</h2></div>
      {resource.loading && <p className="life-loading" role="status">正在加载…</p>}
      <ErrorNotice message={resource.error} retry={resource.reload} />
      {data && <>
        {report.totals && <ul className="counts report-totals">
          {report.totals.map(({ key, label }) => <li key={key}>{label}<strong>{data[key] == null ? '—' : key === 'orderCompletionRate' ? (Number(data[key]) * 100).toFixed(1) + '%' : data[key]}</strong></li>)}
        </ul>}
        {labels.length ? <>
          {report.path === 'top10' ? <Ranking rows={labels.map((label, i) => ({
            label, value: values[0][i], text: format(values[0][i]) + ' 份',
          }))} /> : <>
            <ul className="legend">
              <li>{labels[active]}</li>
              {report.series.map(({ key, label }, i) =>
                <li key={key}><i className={'series-' + i} />{label} <strong>{format(values[i][active])}</strong></li>)}
            </ul>
            <div className="trend">
              <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                <line x1={x(active)} x2={x(active)} y2="100" stroke="currentColor" strokeDasharray="3 3" />
                {values.map((series, i) => <path key={i} fill="none" stroke={i ? '#7e6aba' : 'var(--primary)'}
                  strokeWidth="2.5" d={trendPath(series, labels.length, rangeMax)} />)}
              </svg>
              {values.map((series, i) => Number.isFinite(series[active]) &&
                <i key={i} className={'series-' + i} style={{ left: x(active) + '%', bottom: series[active] / rangeMax * 100 + '%' }} />)}
              <input type="range" min={0} max={labels.length - 1} value={active}
                aria-label={report.title + '日期'} aria-valuetext={[labels[active], ...values.map(series => format(series[active]))].join('，')}
                onChange={event => select(Number(event.target.value))}
                onPointerMove={event => {
                  if (event.pointerType !== 'mouse' || event.buttons) return
                  const rect = event.currentTarget.getBoundingClientRect()
                  select(Math.max(0, Math.round((event.clientX - rect.left) / rect.width * (labels.length - 1))))
                }} />
            </div>
            <div className="trend-axis"><span>{labels[0]}</span>{labels.length > 1 && <span>{labels.at(-1)}</span>}</div>
          </>}
          <details className="chart-table">
            <summary>查看明细</summary>
            <Table headers={[report.heading, ...report.series.map(({ label }) => label)]}>
              {labels.map((label, index) => <tr key={index} className={report.path !== 'top10' && active === index ? 'trend-active' : ''}
                onMouseEnter={() => select(index)} onClick={() => select(index)}><td>{label}</td>{values.map((series, item) => <td key={item}>{format(series[index])}</td>)}</tr>)}
            </Table>
          </details>
        </> : <Empty />}
      </>}
    </section>
  )
}
