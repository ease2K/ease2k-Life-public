import { DataTable, CopyId, LoadingRows } from '@life/admin-ui'
import { useEffect, useRef, useState } from 'react'
import { Plus, RefreshCw, Search } from 'lucide-react'
import { api, listPath, message, type Page, type Shop } from './platform'
import { campaignPath, draft, orderStates, phase, tradeId, tradePath, tradeRoot, voucherRoot } from './voucher-data'

type Voucher = {
  id: number; title: string; subTitle?: string; rules: string; shopName?: string; shopId: number
  payValue: number; actualValue: number; status: number; beginTime?: string; endTime?: string
  validDays: number; stock?: number; orderCount: number; usedCount: number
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

export default function Vouchers({ compensation }: { compensation: boolean }) {
  const [tab, choose] = useState(compensation ? 4 : 0)
  return <>
    <div className="tabs">{['券与活动', '交易订单', '退款记录', '核销记录', '异常补偿'].map((label, i) =>
      <button key={label} aria-pressed={tab === i} onClick={() => choose(i)}>{label}</button>)}</div>
    {tab === 0 ? <Campaigns /> : <Trades key={tab} tab={tab} />}
  </>
}

function Campaigns() {
  const [type, setType] = useState(0)
  const [keyword, search] = useState('')
  const [page, go] = useState(1)
  const [version, refresh] = useState(0)
  const [creating, create] = useState(false)
  const [selected, select] = useState<Voucher>()
  const [pending, confirm] = useState<Voucher>()
  const prompt = useRef<HTMLDialogElement>(null)
  useEffect(() => { if (pending) prompt.current?.showModal() }, [pending])
  const [notice, notify] = useState('')
  const [failure, fail] = useState('')
  const [busy, setBusy] = useState(false)
  const { rows, error } = useRows<Voucher>(campaignPath(type, keyword, page), version)
  const sale = type === 1

  async function toggle(row: Voucher) {
    const listed = row.status === 2
    const action = listed ? '上架' : '下架'
    if (busy || pending?.id !== row.id) return
    setBusy(true)
    fail('')
    notify('')
    try {
      await api({ path: voucherRoot + '/' + row.id + '?listed=' + listed, method: 'PUT' })
      notify('已' + action + ' · ' + row.title)
    } catch (e) { fail(message(e)) } finally {
      setBusy(false)
      confirm(undefined)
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
    {error ? <p role="alert" className="life-error">{error}</p> : !rows ? <LoadingRows /> :
      !rows.items.length ? <p className="life-empty">暂无匹配的到店券</p> : <>
        <DataTable headers={['券名与商铺', sale ? '活动时段' : '使用规则', '售价 / 面值', sale ? '余量' : '状态', '订单 / 核销', '操作']}>
        {rows.items.map(row => <tr key={row.id}>
          <td><strong>{row.title}</strong><small>#{row.id} · {row.shopName || '商铺 #' + row.shopId}</small></td>
          <td>{sale ? <>{row.beginTime}<small>至 {row.endTime}</small></> : row.rules}</td>
          <td>{money(row.payValue)}<small>面值 {money(row.actualValue)}</small><small>支付后 {row.validDays} 天有效</small></td>
          <td>{sale ? <>{row.stock}<small>{phase(row)}</small></> : <span className={row.status === 1 ? 'ENABLED' : 'DISABLED'}>
            {['', '已上架', '已下架', '已过期'][row.status]}</span>}</td>
          <td>{row.orderCount} / {row.usedCount}</td>
          <td><button className="link" onClick={() => select(row)}>查看记录</button>
            {!sale && [1, 2].includes(row.status) && <button disabled={busy}
              className={row.status === 1 ? 'danger' : 'link'} onClick={() => confirm(row)}>
              {row.status === 1 ? '下架' : '上架'}</button>}</td>
        </tr>)}
      </DataTable>
        <Pager page={page} more={rows.hasMore} change={go} />
      </>}
    {/* 仅确认当前选中的券，不在打开或取消弹窗时发送变更。 */}
    {pending && <dialog ref={prompt} aria-labelledby="listing-title" onCancel={event => {
      event.preventDefault()
      if (!busy) confirm(undefined)
    }}>
      <h2 id="listing-title">{pending.status === 1 ? '下架' : '上架'}到店券</h2>
      <p><strong>{pending.title}</strong> · {pending.shopName || '商铺 #' + pending.shopId}</p>
      <p>{money(pending.payValue)} 抵 {money(pending.actualValue)} · 券编号 {pending.id}</p>
      <p>{pending.status === 1 ? '下架后顾客无法再购买，已售出的券仍可使用。' : '上架后顾客可在商铺详情页购买。'}</p>
      <div className="actions">
        <button type="button" disabled={busy} onClick={() => confirm(undefined)}>取消</button>
        <button type="button" disabled={busy} className={pending.status === 1 ? 'stop' : 'primary'}
          onClick={() => void toggle(pending)}>{busy ? '正在处理…' : pending.status === 1 ? '确认下架' : '确认上架'}</button>
      </div>
    </dialog>}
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
    {error ? <p className="life-error" role="alert">{error}</p> : !rows ? <LoadingRows /> :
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
        <label>支付后有效天数<input type="number" name="validDays" min={1} max={3650} defaultValue={30} required /></label>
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

type Trade = {
  id: string; title?: string; status: number; shopId?: number; payAmount?: number; createTime?: string
  employeeId?: number; useTime?: string; retries?: number; lastError?: string; nextRetry?: string
}
type Entry = { remark: string; operatorId?: number; operatorType: string; afterStatus: number; createTime: string }

function Trades({ tab }: { tab: number }) {
  const [page, go] = useState(1)
  const [version, refresh] = useState(0)
  const [id, select] = useState('')
  const [state, filter] = useState(0)
  const [invalid, setInvalid] = useState(false)
  const { rows, error } = useRows<Trade>(tradePath(tab, page, state), version)
  return <>
    {tab === 1 && <>
      <form className="filters" onSubmit={event => {
        event.preventDefault()
        const order = tradeId(String(new FormData(event.currentTarget).get('order')))
        setInvalid(!order)
        if (order) select(order)
      }}>
        <label>按订单号查流水<input name="order" inputMode="numeric" placeholder="输入订单号，可带 #"
          aria-invalid={invalid} onChange={() => setInvalid(false)} /></label>
        <button className="primary"><Search size={16} />查看流水</button>
      </form>
      {invalid && <p className="life-error" role="alert">请输入有效的正整数订单号，最多 19 位。</p>}
    </>}
    <div className="summary">
      {tab === 1 ? <label>订单状态 <select value={state} onChange={event => {
        filter(Number(event.target.value))
        go(1)
      }}>
        {orderStates.map((label, index) => <option key={index} value={index}>{label || '全部状态'}</option>)}
      </select></label> : <p>只读审计 · 到店券由本店员工核销</p>}
      <button onClick={() => refresh(v => v+1)}><RefreshCw size={16} />刷新</button></div>
    {error ? <p role="alert">{error}</p> : !rows ? <LoadingRows /> : !rows.items.length ?
      <p className="life-empty">暂无记录</p> :
      <DataTable headers={['订单号', ...(tab === 4 ? ['处理状态', '失败次数', '下次重试'] : ['券名与门店', '售价', '订单状态']), '操作']}>
        {rows.items.map(row => <tr key={row.id}><td><CopyId value={row.id} /><small>{row.createTime}</small></td>
          {tab === 4 ? <>
            <td>{String(row.status) === 'FAILED' ? '重试耗尽' : '排队中'}<small>{row.lastError}</small></td>
            <td>{row.retries}</td><td>{String(row.status) === 'FAILED' ? '—' : row.nextRetry}</td>
          </> : <>
            <td>{row.title}<small>门店 #{row.shopId}</small></td>
            <td>{row.payAmount == null ? '—' : money(row.payAmount)}</td>
            <td>{orderStates[row.status]}{row.useTime && <small>{row.useTime} · 员工 #{row.employeeId ?? '—'}</small>}</td>
          </>}
          <td><button className="link" onClick={() => select(row.id)}>交易流水</button></td>
        </tr>)}
      </DataTable>}
    <Pager page={page} more={!!rows?.hasMore} change={go} />
    {id && <Audit id={id} close={() => select('')} />}
  </>
}

function Audit({ id, close }: { id: string; close: () => void }) {
  const modal = useRef<HTMLDialogElement>(null)
  const [result, show] = useState<[Trade, Entry[]]>()
  const [error, fail] = useState('')
  useEffect(() => {
    modal.current?.showModal()
    const controller = new AbortController()
    const signal = controller.signal
    const path = tradeRoot + '/' + id
    Promise.all([api<Trade>({ path, signal }), api<Entry[]>({ path: path + '/logs', signal })])
      .then(data => { if (!signal.aborted) show(data) }).catch(e => { if (!signal.aborted) fail(message(e)) })
    return () => controller.abort()
  }, [id])
  return <dialog ref={modal} className="editor" aria-label="交易流水" onCancel={close}>
    <h2>订单 #{id}</h2>
    {error ? <p role="alert">{error}</p> : !result ? <LoadingRows /> : <>
      <p>{result[0].title} · 门店 #{result[0].shopId} · {orderStates[result[0].status]}</p>
      {!result[1].length && <p>历史订单无交易流水</p>}
      {result[1].map(entry => <article key={entry.afterStatus} className="review-row">
        <div>{entry.remark}<small>{entry.createTime} · {entry.operatorType === 'SYSTEM' ? '系统' :
          (entry.operatorType === 'USER' ? '顾客 #' : '员工 #') + entry.operatorId}</small></div>
        <strong>{orderStates[entry.afterStatus]}</strong>
      </article>)}
    </>}
    <div className="actions"><button onClick={close}>关闭</button></div>
  </dialog>
}
