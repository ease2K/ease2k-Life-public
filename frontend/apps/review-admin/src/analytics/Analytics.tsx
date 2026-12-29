import { spotlight } from '@life/shared-theme/spotlight'
import { useEffect, useState } from 'react'
import { RefreshCw } from 'lucide-react'
import { api, message } from '../platform'
import { Chart, Trend } from './Chart'
import { compareReport, customQuery, periodDays, previousPeriod, type ComparedReport, type Period, csv, download, exportComparison, exportTrend, cards, format, labels, orderStates, rangeError, ranges, type Report, type Row, type Values } from './data'
import './analytics.css'

const root = '/platform/analytics/'
const merchant = import.meta.env.VITE_MERCHANT_ORIGIN || (import.meta.env.DEV ? location.protocol + '//' + location.hostname + ':5175' : '')
const todos = [
  ['applications', '待审核入驻', '#/applications'], ['reports', '待处理举报', '#/reports'],
  ['appeals', '外卖退款申诉', merchant && merchant + '/#/appeals'], ['compensations', '到店券待补偿', '#/vouchers?compensation'],
]

// 请求标识和取消信号共同隔离快速切换时的旧结果。
export function useData<T>(path: string | null, refresh: number): { data?: T; error?: string } {
  const id = path + ':' + refresh
  const [state, set] = useState<{ id: string; data?: T; error?: string }>()
  useEffect(() => {
    // 默认上期随本期返回，只有应用自定义对比后才需要第二次查询。
    if (!path) {
      set(undefined)
      return
    }
    const controller = new AbortController()
    const signal = controller.signal
    api<T>({ path: root + path, signal }).then(data => {
      if (!signal.aborted) set({ id, data })
    }).catch(error => { if (!signal.aborted) set({ id, error: message(error) }) })
    return () => controller.abort()
  }, [path, id])
  return state?.id === id ? state : {}
}

function Todos({ refresh }: { refresh: number }) {
  const { data, error } = useData<Values>('todos', refresh)
  return <section><h2>运营待办 · 当前</h2>{!data ? <p>{error || '正在读取…'}</p> :
    todos.map(([key, name, href]) => href
      ? <a className="an-row" href={href} key={key}>{name}<b>{data[key]} ›</b></a>
      : <div className="an-row" key={key}>{name}（商家后台）<b>{data[key]}</b></div>)}</section>
}

function Ranking({ query, refresh, content }: { query: string; refresh: number; content?: boolean }) {
  const kinds = content ? ['liked', 'discussed', 'shopPosts', 'shopComments'] : ['netFen', 'completed', 'verified', 'score', 'reviews']
  const [kind, sort] = useState(kinds[0])
  const [page, turn] = useState(1)
  const [size, resize] = useState(10)
  const { data, error } = useData<{ items: Row[]; hasMore: boolean }>(
    'rankings?' + query + '&kind=' + kind + '&page=' + page + '&size=' + size, refresh)
  return <section><div className="an-head"><h2>{content ? '内容排行' : '商铺排行'}</h2>
    <select aria-label="排行指标" value={kind} onChange={e => { sort(e.target.value); turn(1) }}>
      {kinds.map(k => <option key={k} value={k}>{labels[k]}</option>)}
    </select>
    <select aria-label="每页数量" value={size} onChange={e => { resize(Number(e.target.value)); turn(1) }}>
      <option value={10}>10 条</option><option value={20}>20 条</option></select></div>
    {!data ? <p>{error || '正在读取…'}</p> : <>
      <button disabled={!data.items.length} onClick={() => download(labels[kind] + '-第' + page + '页', csv([
        ['名次', '名称', labels[kind] + (kind.endsWith('Fen') ? '（分）' : '')],
        ...data.items.map((row, i) => [(page - 1) * size + i + 1, row.label, row.amount]),
      ]))}>导出本页</button>
      {!data.items.length && <p>暂无数据</p>}
      {data.items.map((row, i) => <div className="an-row" key={i}><span>{(page - 1) * size + i + 1}　{row.label}</span>
        <b>{format(kind, row.amount)}</b></div>)}
      <div className="an-row"><button disabled={page === 1} onClick={() => turn(page - 1)}>上一页</button>
        第 {page} 页<button disabled={!data.hasMore} onClick={() => turn(page + 1)}>下一页</button></div>
    </>}
  </section>
}

function rate(value?: number) {
  return value == null ? '—' : value + '%'
}

function Trade({ section, data, query, refresh }: { section: string; data: Report; query: string; refresh: number }) {
  const m = data.metrics
  if (section === 'vouchers') return <>
    <small>下单后支付率 {rate(data.paymentRate)} · 支付后核销率 {rate(data.verifyRate)} · 分别追踪本期下单、本期支付的订单至今。金额只统计有交易流水的新单。</small>
    <div className="an-grid">
      <Trend title="到店券交易" fields={cards.vouchers} data={data} />
      <Chart title="支付券种" mode="pie" rows={[{ label: '普通券', amount: m.regular },
        { label: '秒杀券', amount: m.flash }, { label: '未识别', amount: m.paid - m.regular - m.flash }]} />
      <Trend title="核销与退款" fields={['verifiedFen', 'returnedFen', 'verified', 'returned']} data={data} />
    </div>
  </>
  const hours = new Map(data.hours.map(row => [row.label, row.amount]))
  return <>
    <small>完成率 {rate(data.completion)} · 客单价 {data.averageFen == null ? '—' : format('averageFen', data.averageFen)} · 按下单日统计，成功退款回扣原单营业额。</small>
    <div className="an-grid">
      <Trend title="外卖交易" fields={cards.takeout} data={data} />
      <Chart title="订单状态" mode="pie" rows={orderStates(m)} />
      <Chart title="下单时段" mode="line" rows={Array.from({ length: 24 }, (_, i) => {
        const label = String(i).padStart(2, '0') + ':00'
        return { label, amount: hours.get(label) ?? 0 }
      })} />
      <Trend title="退款与取消" fields={['refundFen', 'canceled']} data={data} />
      <Ranking query={query} refresh={refresh} />
    </div>
  </>
}

const destinations: Record<string, string> = {
  newUsers: 'audience', approved: 'merchants', orders: 'trade', netFen: 'trade',
  paidFen: 'trade?voucher', verified: 'trade?voucher', blogs: 'content', comments: 'content',
}

function Content({ section, data, refresh, query, comparing }: {
  section: string; data: ComparedReport; refresh: number; query: string; comparing: boolean
}) {
  const prior = data.comparison ?? previousPeriod(data)
  const label = data.comparison ? '对比期' : '上期'
  const days = periodDays({ start: data.startDate, end: data.endDate })
  const m = data.metrics
  return <>
    <small className="an-period">
      <span>本期 {data.startDate} 至 {data.endDate}（北京时间）</span>
      {comparing && <span>{label} {prior.start} 至 {prior.end}</span>}
      <span>更新于 {data.generatedAt.replace('T', ' ')}</span>
    </small>
    {data.comparison && <small>
      本期 {days} 天，对比期 {periodDays(prior)} 天。按区间总量比较，含今天的区间只统计到各自更新时间。
      对比期更新于 {data.comparison.generatedAt.replace('T', ' ')}。趋势与排行仍展示本期。
    </small>}
    <div className="an-metrics" data-count={cards[section].length}>{cards[section].map(key => {
      const change = data.changes[key]
      const body = <>
        {labels[key]}<strong>{format(key, m[key])}</strong>
        {comparing && <small className="an-compare-values">
          <span>{label} {format(key, data.previous[key])}</span>
          {data.comparison && <span>差额 {m[key] > data.previous[key] ? '+' : ''}{format(key, m[key] - data.previous[key])}</span>}
          <span>较{label} <b className={change == null ? '' : change > 0 ? 'an-up' : change < 0 ? 'an-down' : ''}>
          {change == null ? '—' : (change > 0 ? '+' : '') + change + '%'}</b></span>
        </small>}
      </>
      const title = comparing ? label + ' ' + format(key, data.previous[key]) : undefined
      return section === 'overview'
        ? <a key={key} className="an-card" {...spotlight} title={title} href={'#/' + destinations[key]}>{body}</a>
        : <div key={key} className="an-card" {...spotlight} title={title}>{body}</div>
    })}</div>
    {section === 'content' ? <>
      <small>举报平均处理时间 {data.minutes == null ? '—' : data.minutes + ' 分钟'} · 点赞与关注仅统计保留的明细。笔记排行按本期发布的可见笔记当前互动数排序。</small>
      <div className="an-grid">
        <div className="an-stack">
          <Trend title="内容与互动" data={data} fields={['blogs', 'comments', 'likes', 'follows']} />
          <Trend title="举报与审核" data={data} fields={['reported', 'resolved', 'hidden']} />
        </div>
        <Ranking content query={query} refresh={refresh} />
      </div>
    </> : section === 'takeout' || section === 'vouchers' ? <Trade section={section} data={data} query={query} refresh={refresh} />
      : section === 'audience' ? <>
      <small>内容活跃按笔记或评论作者去重。交易用户合并到店券支付与外卖完成单的绑定账号。取消关注会回扣原日期。</small>
      <div className="an-grid">
        <Trend title="用户增长" data={data} fields={['newUsers', 'registered', 'activeUsers', 'follows']} />
        <Chart title={'当前用户 · ' + data.snapshot.totalUsers} mode="pie" rows={[
          { label: '正常', amount: data.snapshot.totalUsers - data.snapshot.banned },
          { label: '封禁', amount: data.snapshot.banned }]} />
      </div></> : section === 'merchants' ? <>
      <small>审核通过率 {data.approval == null ? '—' : data.approval + '%'} · 按本期通过及驳回总数计算 · 当前共 {data.snapshot.shops} 家商铺</small>
      <div className="an-grid">
        <Trend title="入驻趋势" data={data} fields={cards.merchants} />
        <Chart title="外卖服务 · 当前" mode="pie" rows={[
          { label: '已开通', amount: data.snapshot.enabled },
          { label: '已停用', amount: data.snapshot.onboarded - data.snapshot.enabled },
          { label: '未开通', amount: data.snapshot.shops - data.snapshot.onboarded }]} />
        <Ranking query={query} refresh={refresh} />
        <div className="an-stack">
          <Chart title="分类 · 当前前十" rows={data.categories.slice(0, 10)} />
          <Chart title="城市 · 当前前十" rows={data.regions.slice(0, 10)} />
          <Chart title="商圈 · 当前前十" rows={data.areas.slice(0, 10)} />
        </div>
      </div></> : <div className="an-grid">
      <Trend title="交易趋势" data={data} fields={['netFen', 'paidFen', 'orders', 'verified']} />
      <Chart title="外卖订单状态" mode="pie" rows={orderStates(m)} />
      <Trend title="增长趋势" data={data} fields={['newUsers', 'approved', 'blogs', 'comments']} />
      <Chart title="商铺分类 · 当前前十" rows={data.categories.slice(0, 10)} />
      <section><h2>外卖净营业额 · 前十</h2>{!data.top.length && <p className="an-empty">暂无完成订单</p>}
        {data.top.map((row, i) => <div className="an-row" key={i}><span>{i + 1}　{row.label}</span><b>{format('netFen', row.amount)}</b></div>)}</section>
      <Todos refresh={refresh} />
    </div>}
  </>
}

// 两组日期使用独立表单。未提交或校验失败的输入不改变已展示的指标和导出范围。
function DateForm({ initial, comparison, apply }: {
  initial?: Period; comparison?: boolean; apply: (period: Period) => void
}) {
  const [warning, warn] = useState('')
  const prefix = comparison ? '对比' : '本期'
  return <form className="an-actions" onChange={() => warn('')} onSubmit={event => {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const start = String(form.get('start'))
    const end = String(form.get('end'))
    const problem = rangeError(start, end)
    warn(problem)
    if (!problem) apply({ start, end })
  }}>
    <label>{prefix}开始日期<input required type="date" name="start" defaultValue={initial?.start} /></label>
    <label>{prefix}结束日期<input required type="date" name="end" defaultValue={initial?.end} /></label>
    <button>{comparison ? '应用对比' : '应用'}</button>
    <small>北京时间，含首尾最多 90 天{comparison && '，可与本期天数不同'}</small>
    {warning && <span role="alert">{warning}</span>}
  </form>
}

export default function Analytics({ section, voucher }: { section: string; voucher: boolean }) {
  // 标签由路由驱动，浏览器前进和后退也能恢复对应交易页。
  const trade = voucher ? 'vouchers' : 'takeout'
  const page = section === 'trade' ? trade : section
  const [range, choose] = useState('LAST_7_DAYS')
  const [dates, setDates] = useState({ start: '', end: '' })
  const [version, refresh] = useState(0)
  const [reference, setReference] = useState<Period>()
  const [editingReference, editReference] = useState(false)
  const query = range === 'CUSTOM' ? customQuery(dates) : 'range=' + range
  const endpoint = (section === 'audience' ? 'users' : page) + '?'
  const { data, error } = useData<Report>(endpoint + query, version)
  const otherQuery = reference && customQuery(reference)
  // 相同自定义日期复用同一结果，避免两次读数不同。加载或失败时不回退成默认上期。
  const samePeriod = reference && (query === otherQuery ||
    (reference.start === data?.startDate && reference.end === data.endDate))
  const other = useData<Report>(otherQuery && !samePeriod ? endpoint + otherQuery : null, version)
  const baseline = samePeriod ? data : other.data
  const compared = !reference ? data : data && baseline && compareReport(page, data, baseline)
  const initial = reference ?? (data && previousPeriod(data))
  const [custom, edit] = useState(false)
  return <div className="analytics">
    {section === 'trade' && <div className="tabs">
      <button aria-pressed={trade === 'takeout'} onClick={() => location.hash = '#/trade'}>外卖交易</button>
      <button aria-pressed={trade === 'vouchers'} onClick={() => location.hash = '#/trade?voucher'}>到店券交易</button>
    </div>}
    <div className="an-actions">
      <strong>本期</strong>
      {Object.entries(ranges).map(([key, title]) => <button key={key} aria-pressed={range === key}
        onClick={() => { edit(key === 'CUSTOM'); if (key !== 'CUSTOM') choose(key) }}>{title}</button>)}
      <button onClick={() => refresh(version + 1)}><RefreshCw size={15} />刷新</button>
      <button disabled={!data} onClick={() => data && download(page + '-' + data.startDate + '-' + data.endDate, exportTrend(data))}>导出趋势</button>
      <button disabled={!compared} onClick={() => compared && download(page + '-对比-' + compared.startDate + '-' + compared.endDate
        + (reference ? '-与-' + reference.start + '-' + reference.end : ''), exportComparison(page, compared))}>导出指标对比</button>
    </div>
    {custom && <DateForm initial={dates} apply={period => { setDates(period); choose('CUSTOM') }} />}
    <div className="an-actions">
      <strong>对比期</strong>
      <button aria-pressed={!reference} onClick={() => {
        editReference(false)
        setReference(undefined)
      }}>紧邻上期</button>
      <button aria-pressed={!!reference} aria-expanded={editingReference}
        onClick={() => editReference(!editingReference)}>自定义对比</button>
      {reference && <small>已应用 {reference.start} 至 {reference.end}</small>}
    </div>
    {editingReference && <DateForm comparison initial={initial} apply={period => {
      setReference(period)
      editReference(false)
    }} />}
    {reference && !baseline && (other.error
      ? <div role="alert">对比期读取失败，{other.error} <button onClick={() => refresh(version + 1)}>重试</button></div>
      : !error && <p role="status">正在读取对比期…</p>)}
    {error ? <div role="alert">{error}<button onClick={() => refresh(version + 1)}>重试</button></div>
      : data ? <Content query={query} section={page} data={compared ?? data} comparing={!!compared} refresh={version} /> : <p role="status">正在读取统计数据…</p>}
  </div>
}
