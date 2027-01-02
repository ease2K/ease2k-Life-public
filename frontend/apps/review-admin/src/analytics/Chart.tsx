import { useEffect, useRef, useState } from 'react'
import { subscribeTheme } from '@life/shared-theme/mode'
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
  const chartRef = useRef<echarts.ECharts | null>(null)
  const modeRef = useRef(mode)
  modeRef.current = mode
  const empty = !rows.some(row => row.amount)

  // 从当前主题计算 SVG 图表的文字、轴线、图例与提示框配色。
  function readTheme(el: HTMLDivElement) {
    const theme = getComputedStyle(el)
    const style = { color: theme.color }
    const tooltip = {
      backgroundColor: theme.getPropertyValue('--life-surface').trim(),
      borderColor: theme.getPropertyValue('--life-line').trim(),
      textStyle: { color: theme.getPropertyValue('--life-ink').trim() },
    }
    const axisStyle = { axisLabel: { color: style.color }, axisLine: { lineStyle: { color: style.color } } }
    const legendStyle = { textStyle: style, pageTextStyle: style, pageIconColor: style.color }
    return { textStyle: style, tooltip, axisStyle, legendStyle }
  }

  // 仅在容器挂载/清空切换时创建或销毁实例，避免父级重渲染重建整个 SVG 图表。
  useEffect(() => {
    const el = ref.current
    if (!el || empty) return
    const chart = echarts.init(el, undefined, { renderer: 'svg' })
    chartRef.current = chart
    // 图表文字由 SVG 绘制，系统切换深浅色时同步刷新轴、图例与提示框。
    const unsubscribe = subscribeTheme(() => {
      if (!ref.current) return
      const t = readTheme(ref.current)
      chart.setOption(modeRef.current === 'pie'
        ? { textStyle: t.textStyle, tooltip: t.tooltip, legend: t.legendStyle }
        : { textStyle: t.textStyle, tooltip: t.tooltip, xAxis: t.axisStyle, yAxis: t.axisStyle })
    })
    const observer = new ResizeObserver(() => chart.resize())
    observer.observe(el)
    return () => {
      unsubscribe()
      observer.disconnect()
      chart.dispose()
      chartRef.current = null
    }
  }, [empty])

  // 数据或图表形态变化时复用实例增量更新配置。
  useEffect(() => {
    const el = ref.current
    const chart = chartRef.current
    if (!el || !chart || empty) return
    const pie = mode === 'pie'
    const t = readTheme(el)
    const axis = {
      type: 'category', data: rows.map(row => row.label), axisTick: { show: false },
      axisLabel: { hideOverlap: true, width: 90, overflow: 'truncate', color: t.textStyle.color },
      axisLine: { lineStyle: { color: t.textStyle.color } },
    }
    const scale = {
      type: 'value', splitLine: { lineStyle: { color: '#95a4be33' } },
      axisLabel: { color: t.textStyle.color },
      axisLine: { lineStyle: { color: t.textStyle.color } },
    }
    chart.setOption({
      color: ['#396fea', '#13a38d', '#eb9942', '#956bea', '#e46278'],
      textStyle: t.textStyle,
      animation: !matchMedia('(prefers-reduced-motion: reduce)').matches,
      tooltip: { trigger: pie ? 'item' : 'axis', renderMode: 'richText', confine: true, ...t.tooltip },
      grid: { top: 16, bottom: 12, left: 8, right: 18, outerBoundsMode: 'same', outerBoundsContain: 'axisLabel' },
      ...(pie
        ? { legend: { type: 'scroll', bottom: 0, ...t.legendStyle } }
        : mode === 'bar'
          ? { yAxis: { ...axis, inverse: true }, xAxis: scale }
          : { xAxis: axis, yAxis: scale }),
      series: [{ type: mode, radius: ['48%', '73%'], center: ['50%', '44%'], label: { show: false },
        barMaxWidth: 16, showSymbol: rows.length < 12, areaStyle: { opacity: 0.09 },
        data: rows.map(row => ({ name: row.label, value: row.amount })) }],
    }, { notMerge: true })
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
