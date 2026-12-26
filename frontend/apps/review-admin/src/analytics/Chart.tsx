import { useEffect, useRef, useState } from 'react'
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import { labels, type Report, type Row } from './data'

echarts.use([BarChart, LineChart, PieChart, GridComponent, TooltipComponent, LegendComponent, SVGRenderer])

// 只通过富文本渲染器显示商铺名称，避免把业务文本拼进 HTML 提示框。
export function Chart({ title, rows, mode = 'bar', action }: {
  title: string; rows: Row[]; mode?: 'line' | 'pie' | 'bar'; action?: React.ReactNode
}) {
  const ref = useRef<HTMLDivElement>(null)
  const empty = !rows.some(row => row.amount)
  useEffect(() => {
    if (!ref.current || empty) return
    const chart = echarts.init(ref.current, undefined, { renderer: 'svg' })
    const pie = mode === 'pie'
    const axis = { type: 'category', data: rows.map(row => row.label), axisTick: { show: false },
      axisLabel: { hideOverlap: true, width: 90, overflow: 'truncate' } }
    const scale = { type: 'value', splitLine: { lineStyle: { color: '#95a4be33' } } }
    const textStyle = { color: getComputedStyle(ref.current).color }
    chart.setOption({
      color: ['#396fea', '#13a38d', '#eb9942', '#956bea', '#e46278'],
      textStyle,
      animation: !matchMedia('(prefers-reduced-motion: reduce)').matches,
      tooltip: { trigger: pie ? 'item' : 'axis', renderMode: 'richText', confine: true },
      grid: { top: 16, bottom: 30, left: mode === 'bar' ? 100 : 58, right: 20 },
      ...(pie ? { legend: { bottom: 0, textStyle } } : mode === 'bar'
        ? { yAxis: { ...axis, inverse: true }, xAxis: scale } : { xAxis: axis, yAxis: scale }),
      series: [{ type: mode, radius: ['48%', '73%'], center: ['50%', '44%'], label: { show: false },
        barMaxWidth: 16, showSymbol: rows.length < 12, areaStyle: { opacity: 0.09 },
        data: rows.map(row => ({ name: row.label, value: row.amount })) }],
    })
    const observer = new ResizeObserver(() => chart.resize())
    observer.observe(ref.current)
    return () => { observer.disconnect(); chart.dispose() }
  }, [rows, mode, empty])
  return <section><div className="an-head"><h2>{title}</h2>{action}</div>
    {empty ? <p className="an-empty">暂无数据</p> : <div ref={ref} className="an-chart" role="img"
      aria-label={title + '，' + rows.map(row => row.label + ' ' + row.amount).join('，')} />}</section>
}

export function Trend({ title, data, fields }: { title: string; data: Report; fields: string[] }) {
  const [selected, select] = useState(fields[0])
  const key = fields.includes(selected) ? selected : fields[0]
  const money = key.endsWith('Fen')
  return <Chart title={title + (money ? '（元）' : '')} mode="line"
    action={<select aria-label={title} value={key} onChange={e => select(e.target.value)}>
      {fields.map(field => <option key={field} value={field}>{labels[field]}</option>)}</select>}
    rows={Object.entries(data.trend).map(([label, row]) => ({ label, amount: row[key] / (money ? 100 : 1) }))} />
}
