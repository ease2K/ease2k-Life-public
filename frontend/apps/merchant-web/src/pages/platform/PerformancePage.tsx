import { useCallback, useState } from 'react'
import { api } from '../../api'
import { Empty, ErrorNotice, Field, Table, money, useResource } from '../../components/common/ui'

import { percent, summarize } from '../../utils/performance-data'
import type { Totals } from '../../utils/performance-data'

type Shop = Totals & { id: number; name: string; enabled: boolean }

function average({ turnover, completed }: Totals) {
  return completed ? money(turnover / completed) : '—'
}

export function Highlights({ totals }: { totals: Totals }) {
  return <>
    <ul className="counts performance">
      <li>营业额<strong>{money(totals.turnover)}</strong></li>
      <li>订单总数<strong>{totals.orders}</strong></li>
      <li>已完成<strong>{totals.completed}</strong></li>
      <li>完成率<strong>{percent(totals.completed, totals.orders)}</strong></li>
      <li>客单价<strong>{average(totals)}</strong></li>
    </ul>
    <p className="muted">按下单日期统计，营业额与客单价只计已完成订单，并扣除已批准的售后退款。</p>
  </>
}

export default function PlatformPerformance() {
  const [days, setDays] = useState(7)
  const load = useCallback((signal: AbortSignal) =>
    api<Shop[]>('/platform/shops/performance', { query: { days }, signal }), [days])
  const { data, loading, error, reload } = useResource(load)
  const totals = data && summarize(data)

  return <div className="reports">
    <section className="panel overview">
      <div className="toolbar">
        <Field label="统计周期（北京时间）">
          <select value={days} onChange={event => setDays(Number(event.target.value))}>
            <option value="1">今天</option><option value="7">近 7 天</option><option value="30">近 30 天</option>
          </select>
        </Field>
        <button className="button" onClick={reload} disabled={loading}>刷新</button>
      </div>
      {loading && <p className="life-loading" role="status">正在汇总门店订单…</p>}
      <ErrorNotice message={error} retry={reload} />
      {totals && <Highlights totals={totals} />}
    </section>
    {data && totals && <section className="panel overview">
      <div className="section-heading"><h2>门店营业额排行</h2><span className="muted">共 {data.length} 家</span></div>
      {data.length ? <Table headers={['门店', '营业额', '营业额占比', '订单总数', '已完成', '完成率', '客单价']}>
        {data.map(row => <tr key={row.id}>
          <td><strong>{row.name}</strong> #{row.id}{!row.enabled && '（已停用）'}</td>
          <td>{money(row.turnover)}</td>
          <td><div className="revenue-share">
            <meter aria-label={row.name + '营业额占比'} max={totals.turnover || 1} value={row.turnover} />
            {percent(row.turnover, totals.turnover)}
          </div></td>
          <td>{row.orders}</td><td>{row.completed}</td>
          <td>{percent(row.completed, row.orders)}</td><td>{average(row)}</td>
        </tr>)}
      </Table> : <Empty text="暂无已开通外卖的门店" />}
    </section>}
  </div>
}
