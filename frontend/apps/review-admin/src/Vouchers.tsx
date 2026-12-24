import { useEffect, useRef, useState } from 'react'
import { Plus, RefreshCw, Search } from 'lucide-react'
import { api, listPath, message, type Page, type Shop } from './platform'
import { campaignPath, draft, orderStates, phase, voucherRoot } from './voucher-data'

type Voucher = {
  id: number; title: string; subTitle?: string; rules: string; shopName?: string; shopId: number
  payValue: number; actualValue: number; status: number; beginTime?: string; endTime?: string
  stock?: number; orderCount: number; usedCount: number
}
type Order = { id: string; userId: number; status: number; createdAt: string; usedAt?: string }
type Rows<T> = { items: T[]; hasMore: boolean }

function money(value: number) {
  return '¥' + (value / 100).toFixed(2)
}

// 切换券种或关闭明细时中止请求，避免上一页响应覆盖当前列表。
function useRows<T>(path: string, version = 0) {
  const [rows, setRows] = useState<Rows<T>>()
  const [error, fail] = useState('')
  useEffect(() => {
    const request = new AbortController()
    setRows(undefined)
    fail('')
    api<Rows<T>>({ path, signal: request.signal }).then(data => {
      if (!request.signal.aborted) setRows(data)
    }).catch(e => { if (!request.signal.aborted) fail(message(e)) })
    return () => request.abort()
  }, [path, version])
  return { rows, error }
}

function Pager({ page, more, change }: { page: number; more: boolean; change: (page: number) => void }) {
  return <footer><button disabled={page === 1} onClick={() => change(page - 1)}>上一页</button>
    第 {page} 页<button disabled={!more} onClick={() => change(page + 1)}>下一页</button></footer>
}

export default function Vouchers() {
  const [type, setType] = useState(0)
  const [keyword, search] = useState('')
  const [page, go] = useState(1)
  const [version, refresh] = useState(0)
  const [creating, create] = useState(false)
  const [selected, select] = useState<Voucher>()
  const [notice, notify] = useState('')
  const [failure, fail] = useState('')
  const [busy, setBusy] = useState(false)
  const { rows, error } = useRows<Voucher>(campaignPath(type, keyword, page), version)
  const sale = type === 1

  async function toggle(row: Voucher) {
    const listed = row.status === 2
    const action = listed ? '上架' : '下架'
    if (busy || !window.confirm('确认' + action + '「' + row.title + '」？')) return
    setBusy(true)
    fail('')
    notify('')
    try {
      await api({ path: voucherRoot + '/' + row.id + '?listed=' + listed, method: 'PUT' })
      notify('已' + action + ' · ' + row.title)
    } catch (e) { fail(message(e)) } finally {
      setBusy(false)
      refresh(v => v + 1)
    }
  }

  return <>
    <div className="summary">
      <div className="tabs">{['普通优惠券', '秒杀活动'].map((label, index) =>
        <button key={label} aria-pressed={type === index} disabled={busy} onClick={() => {
          setType(index)
          go(1)
          notify('')
          fail('')
        }}>{label}</button>)}</div>
      <button className="primary" disabled={busy} onClick={() => create(true)}><Plus size={16} />
        {sale ? '新建秒杀' : '新建普通券'}</button>
    </div>
    <form className="filters" onSubmit={event => {
      event.preventDefault()
      search(String(new FormData(event.currentTarget).get('keyword')))
      go(1)
      refresh(v => v + 1)
    }} key={version + ':' + keyword}>
      <label>搜索到店券<input name="keyword" defaultValue={keyword} placeholder="券名、商铺名称或编号" maxLength={128} /></label>
      <button className="primary"><Search size={16} />查询</button>
      <button type="button" onClick={() => refresh(v => v + 1)}><RefreshCw size={16} />刷新</button>
    </form>
    <p className="policy">{sale ? '活动时间为北京时间。剩余库存按已入库订单计算，未扣除排队中的请求。' :
      '上架后在点评商铺详情展示，下架不影响已有订单。'}</p>
    {notice && <p role="status" className="life-success">{notice}</p>}
    {failure && <p role="alert" className="life-error">{failure}</p>}
    {error ? <p role="alert" className="life-error">{error}</p> : !rows ? <p className="life-loading">正在加载…</p> :
      !rows.items.length ? <p className="life-empty">暂无匹配的到店券</p> : <>
        <div className="table-wrap"><table><thead><tr>
          <th>券名与商铺</th><th>{sale ? '活动时段' : '使用规则'}</th><th>售价 / 面值</th>
          <th>{sale ? '余量' : '状态'}</th><th>订单 / 核销</th><th>操作</th>
        </tr></thead><tbody>{rows.items.map(row => <tr key={row.id}>
          <td><strong>{row.title}</strong><small>#{row.id} · {row.shopName || '商铺 #' + row.shopId}</small></td>
          <td>{sale ? <>{row.beginTime}<small>至 {row.endTime}</small></> : row.rules}</td>
          <td>{money(row.payValue)}<small>面值 {money(row.actualValue)}</small></td>
          <td>{sale ? <>{row.stock}<small>{phase(row)}</small></> : <span className={row.status === 1 ? 'ENABLED' : 'DISABLED'}>
            {['', '已上架', '已下架', '已过期'][row.status]}</span>}</td>
          <td>{row.orderCount} / {row.usedCount}</td>
          <td><button className="link" onClick={() => select(row)}>查看记录</button>
            {!sale && [1, 2].includes(row.status) && <button disabled={busy}
              className={row.status === 1 ? 'danger' : 'link'} onClick={() => toggle(row)}>
              {row.status === 1 ? '下架' : '上架'}</button>}</td>
        </tr>)}</tbody></table></div>
        <Pager page={page} more={rows.hasMore} change={go} />
      </>}
    {selected && <Records row={selected} close={() => select(undefined)} />}
    {creating && <Publish type={type} close={() => create(false)} done={id => {
      create(false)
      notify('已发布到店券 #' + id)
      fail('')
      search('')
      go(1)
      refresh(v => v + 1)
    }} />}
  </>
}

function Records({ row, close }: { row: Voucher; close: () => void }) {
  const modal = useRef<HTMLDialogElement>(null)
  const [page, go] = useState(1)
  const { rows, error } = useRows<Order>(voucherRoot + '/' + row.id + '/records?page=' + page)
  useEffect(() => { modal.current?.showModal() }, [])
  return <dialog ref={modal} className="editor" aria-labelledby="records-title" onCancel={close}>
    <h2 id="records-title">{row.title} · 订单与核销</h2>
    <small>{row.shopName}　{row.subTitle}</small><p>{row.rules}</p>
    {error ? <p className="life-error" role="alert">{error}</p> : !rows ? <p>正在加载…</p> :
      !rows.items.length ? <p className="life-empty">暂无入库订单</p> : <>
        {rows.items.map(item => <article className="review-row" key={item.id}>
          <div>订单 #{item.id}<small>用户 #{item.userId} · {item.createdAt}</small>
            {item.usedAt && <small>核销时间 {item.usedAt}</small>}</div>
          <strong>{orderStates[item.status] || '未知状态'}</strong>
        </article>)}
        <Pager page={page} more={rows.hasMore} change={go} />
      </>}
    <div className="actions"><button onClick={close}>关闭</button></div>
  </dialog>
}

function Publish({ type, close, done }: { type: number; close: () => void; done: (id: number) => void }) {
  const modal = useRef<HTMLDialogElement>(null)
  const [keyword, search] = useState('')
  const [shops, setShops] = useState<Shop[]>()
  const [shopError, report] = useState('')
  const [failure, fail] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => { modal.current?.showModal() }, [])
  useEffect(() => {
    const request = new AbortController()
    const timer = setTimeout(() => {
      api<Page<Shop>>({ path: listPath('shops', 1, { keyword, service: 'ALL' }), signal: request.signal })
        .then(data => { if (!request.signal.aborted) setShops(data.records) })
        .catch(e => { if (!request.signal.aborted) report(message(e)) })
    }, 250)
    return () => { clearTimeout(timer); request.abort() }
  }, [keyword])
  return <dialog className="editor" aria-labelledby="publish-title" ref={modal}
    onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <form onSubmit={async event => {
      event.preventDefault()
      if (busy || !shops?.length) return
      try {
        const body = draft(new FormData(event.currentTarget), type)
        setBusy(true)
        done(await api<number>({ path: voucherRoot, method: 'POST', body }))
      } catch (e) { fail(message(e)) } finally { setBusy(false) }
    }}>
      <h2 id="publish-title">{type ? '新建秒杀活动' : '新建普通优惠券'}</h2>
      <fieldset disabled={busy}>
        <label>搜索商铺<input value={keyword} maxLength={128} placeholder="名称、编号或地址" onChange={event => {
          setShops(undefined)
          report('')
          search(event.target.value)
        }} /></label>
        <label>所属商铺<select name="shop" required defaultValue="" key={keyword}>
          <option value="">{!shops ? '正在查询…' : shops.length ? '请选择商铺' : '未找到商铺，请调整关键词'}</option>
          {shops?.map(shop => <option key={shop.id} value={shop.id}>#{shop.id} {shop.name} · {shop.address}</option>)}
        </select></label>
        {shopError && <p role="alert" className="life-error">{shopError}</p>}
        <label>券名<input name="title" maxLength={255} required /></label>
        <label>副标题（选填）<input name="subTitle" maxLength={255} /></label>
        <div className="field-grid">
          <label>售价（元）<input name="price" inputMode="decimal" placeholder="0.00" required /></label>
          <label>面值（元）<input name="face" inputMode="decimal" placeholder="0.00" required /></label>
        </div>
        <label>使用规则<textarea name="rules" maxLength={1024} rows={3} required /></label>
        {type === 1 && <>
          <label>库存（张）<input name="stock" type="number" min={1} max={2147483647} required /></label>
          <label>开始时间（北京）<input name="begin" type="datetime-local" required /></label>
          <label>结束时间（北京）<input name="end" type="datetime-local" required /></label>
          <small>发布后按设定时间自动开抢和结束，库存与时段不可直接修改。</small>
        </>}
      </fieldset>
      {failure && <p className="life-error" role="alert">{failure}</p>}
      <div className="actions"><button type="button" disabled={busy} onClick={close}>取消</button>
        <button className="primary" disabled={busy || !shops?.length}>{busy ? '发布中…' : '确认发布'}</button></div>
    </form>
  </dialog>
}
