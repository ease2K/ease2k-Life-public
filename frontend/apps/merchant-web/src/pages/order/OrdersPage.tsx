import { CopyId, useViewState } from '@life/admin-ui'
import { orderEventLabels as eventLabels } from '@life/shared-types'
import { useCallback, useId, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { replaceRoute } from '../../router/navigation'
import { Search, SlidersHorizontal } from 'lucide-react'
import { api } from '../../api'
import type { Id, Order } from '../../api'
import { Confirm, dateText, ErrorNotice, Field, FormActions, Modal, money, orderStatuses, PageState, Pagination, Status, Table, useOperation, usePage, useResource } from '../../components/common/ui'

// 拒单和取消共用原因提示，文案包含当前操作名称。
const orderReasonRequired = (label: string) => `请输入${label}原因。`

const actions = {
  confirm: '接单',
  rejection: '拒单',
  // 原派送入口会接管骑手任务，确认前明确提示。
  delivery: '商家自送',
  complete: '完成',
  cancel: '取消',
}

type Action = keyof typeof actions
type OrderAction = { action: Action; row: Order }

const statusActions: Record<number, Action[]> = {
  1: ['cancel'],
  2: ['confirm', 'rejection'],
  3: ['delivery', 'cancel'],
  4: ['complete', 'cancel'],
}

const mobileActions: Partial<Record<number, Action>> = { 2: 'confirm', 3: 'delivery', 4: 'complete' }
const loadCounts = (signal: AbortSignal) => api<{ toBeConfirmed: number; confirmed: number; deliveryInProgress: number }>('/order/statistics', { signal })
const emptyFilters = { number: '', phone: '', beginTime: '', endTime: '' }

function orderStatus(status: number) {
  return orderStatuses[status] ?? '状态待确认'
}

function orderDate(value: string) {
  return value ? value.replace('T', ' ') + ':00' : ''
}

function orderQuery(filters: typeof emptyFilters, status: string) {
  return { ...filters, beginTime: orderDate(filters.beginTime), endTime: orderDate(filters.endTime), status }
}

export function OrderStatus({ status }: { status: number }) {
  return <Status active={status === 5} pending={status === 2 || status === 3}>{orderStatus(status)}</Status>
}

export function OrderCards({ rows, actions }: { rows: Order[]; actions: (row: Order) => ReactNode }) {
  return (
    <ul className="order-cards" aria-label="订单列表">
      {rows.map((row) => <li key={row.id}>
        <div className="order-card-heading"><strong>{row.number}</strong><OrderStatus status={row.status} /></div>
        <div className="order-card-footer">
          <strong aria-label="实收金额">{money(row.amount)}</strong>
          <div className="row-actions">{actions(row)}</div>
        </div>
      </li>)}
    </ul>
  )
}

export function Orders({ source, initialStatus, initialOrderId, process, cancel }: {
  source?: { path: string; label: string }
  initialStatus: string; initialOrderId?: Id; process: boolean; cancel: boolean
}) {
  // 列表、移动卡片和详情共用相同操作边界。
  const allowed = (action: Action) => ['cancel', 'rejection'].includes(action) ? cancel : process
  // 通知和快捷入口有明确目标，不套用上一次的订单条件。
  const restore = !initialStatus && !initialOrderId
  const [status, setStatus] = useViewState(restore ? 'orders:status' : undefined, initialStatus)
  const [detailsId, setDetailsId] = useState(initialOrderId)
  const [pending, setPending] = useState<OrderAction>()
  const [filters, setFilters] = useViewState(restore ? 'orders:filters' : undefined, emptyFilters)
  const [draft, setDraft] = useState(filters)
  const [filterOpen, setFilterOpen] = useState(false)
  const counts = useResource(loadCounts)
  const list = usePage<Order>('/order/conditionSearch', orderQuery(filters, status), 'page', restore)
  const [notice, setNotice] = useState('')
  const [dateError, setDateError] = useState('')
  const extraFiltersId = useId()

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (draft.beginTime && draft.endTime && draft.beginTime > draft.endTime) {
      setDateError('结束时间须晚于开始时间。')
      return
    }
    setNotice('')
    setDateError('')
    const next = { ...draft, number: draft.number.trim(), phone: draft.phone.trim() }
    setFilters(next)
    setDraft(next)
    list.filter(orderQuery(next, status))
    setFilterOpen(false)
  }

  // 表单重置保留状态标签，空结果中的“清除筛选”同时回到全部订单。
  function clearFilters(nextStatus: string) {
    setNotice('')
    setStatus(nextStatus)
    setFilterOpen(false)
    setDraft(emptyFilters)
    setFilters(emptyFilters)
    setDateError('')
    list.filter({ status: nextStatus })
  }

  function toggleFilters() {
    if (filterOpen) {
      setDraft({ ...filters, number: draft.number })
      setDateError('')
    }
    setFilterOpen(!filterOpen)
  }

  function finishAction() {
    if (pending) setNotice(`订单 ${pending.row.number} · ${actions[pending.action]}成功`)
    setPending(undefined)
    setDetailsId(undefined)
    list.reload()
    counts.reload()
  }

  const countMap: Record<string, number | undefined> = {
    2: counts.data?.toBeConfirmed,
    3: counts.data?.confirmed,
    4: counts.data?.deliveryInProgress,
  }
  // 手机下拉与桌面标签共用筛选逻辑，切换布局时保持订单状态。
  function selectStatus(value: string) {
    setNotice('')
    setStatus(value)
    list.filter(orderQuery(filters, value))
  }
  const filterCount = Number(Boolean(filters.phone)) + Number(Boolean(filters.beginTime || filters.endTime))

  const back = source && <button type="button" className="text-button" onClick={() => replaceRoute(source.path)}>返回{source.label}</button>
  const filtered = Boolean(status || filters.number || filterCount)

  return (
    <section className="panel order-list">
      {detailsId == null && back}
      <div className="tabs order-tabs" aria-label="订单状态">
        {[['', '全部订单'], ...Object.entries(orderStatuses)].map(([value, label]) => (
          <button key={value} type="button" data-priority={['', '2', '3'].includes(value)} aria-pressed={status === value} onClick={() => selectStatus(value)}>
            {label}{countMap[value] != null && <small>{countMap[value]}</small>}
          </button>
        ))}
        <select aria-label="切换订单状态" value={status} onChange={event => selectStatus(event.target.value)}>
          <option value="">全部状态</option>
          {Object.entries(orderStatuses).map(([value, label]) =>
            <option key={value} value={value}>{label}{countMap[value] != null ? ' ' + countMap[value] : ''}</option>)}
        </select>
      </div>
      <div className="toolbar">
        <form className={`filters order-filters${filterOpen ? ' filters-open' : ''}`} onSubmit={search} onReset={(event) => { event.preventDefault(); clearFilters(status) }}>
          <Field label="订单号"><input name="number" value={draft.number} onChange={(event) => setDraft({ ...draft, number: event.target.value })} placeholder="输入订单号" /></Field>
          <button className="button order-filter-toggle" type="button" aria-expanded={filterOpen} aria-controls={extraFiltersId} onClick={toggleFilters}>
            <SlidersHorizontal size={16} />筛选{filterCount > 0 && <small>{filterCount}</small>}
          </button>
          <div id={extraFiltersId} className="order-extra-filters">
            <Field label="手机号"><input name="phone" type="tel" value={draft.phone} onChange={(event) => setDraft({ ...draft, phone: event.target.value })} placeholder="输入手机号" /></Field>
            <Field label="开始时间"><input name="beginTime" type="datetime-local" value={draft.beginTime} onChange={(event) => setDraft({ ...draft, beginTime: event.target.value })} /></Field>
            <Field label="结束时间"><input name="endTime" type="datetime-local" value={draft.endTime} onChange={(event) => setDraft({ ...draft, endTime: event.target.value })} /></Field>
          </div>
          <button className="button order-search"><Search size={16} />查询</button>
          <button type="reset" className="text-button order-reset">重置</button>
        </form>
      </div>
      <ErrorNotice message={dateError} />
      {notice && <div className="life-success" role="status">
        <span className="life-message">{notice}</span>
        <button type="button" className="life-action" onClick={() => setNotice('')}>关闭提示</button>
      </div>}
      <Table headers={['订单号', '订单状态', '收货人', '手机号', '下单时间', '实收金额', '操作']}>
        {list.data?.records.map((row) => <tr key={row.id}>
          <td><CopyId value={row.number} /></td><td><OrderStatus status={row.status} /></td>
          <td>{row.consignee || '—'}</td><td>{row.phone || '—'}</td><td>{dateText(row.orderTime)}</td><td>{money(row.amount)}</td>
          <td><div className="row-actions">
            <button className="text-button" type="button" onClick={() => setDetailsId(row.id)}>查看</button>
            <OrderButtons allowed={allowed} row={row} onAction={setPending} />
          </div></td>
        </tr>)}
      </Table>
      {!!list.data?.records.length && <OrderCards rows={list.data.records} actions={(row) => {
        const action = mobileActions[row.status]
        return <>
          <button className="text-button" type="button" onClick={() => setDetailsId(row.id)}>查看详情</button>
          {action && allowed(action) && <button className="button primary" type="button" onClick={() => setPending({ action, row })}>{actions[action]}</button>}
        </>
      }} />}
      <PageState {...list} total={list.data?.total}
        emptyText={filtered ? '没有符合筛选条件的订单' : '本店还没有订单'}
        emptyAction={filtered ? (
          <button type="button" className="life-action" onClick={() => clearFilters('')}>清除筛选</button>
        ) : null}
      />
      {list.data && <Pagination {...list} total={list.data.total} />}
      {detailsId != null && <OrderDetails back={detailsId === initialOrderId && back} allowed={allowed} id={detailsId} onClose={() => setDetailsId(undefined)} onAction={setPending} />}
      {pending && allowed(pending.action) && <OrderConfirmation {...pending} onClose={() => setPending(undefined)} onDone={finishAction} />}
    </section>
  )
}

function OrderButtons({ row, onAction, allowed }: { allowed: (action: Action) => boolean; row: Order; onAction: (pending: OrderAction) => void }) {
  return (statusActions[row.status] ?? []).filter(allowed).map((action) => (
    <button key={action} type="button" className={`text-button ${['cancel', 'rejection'].includes(action) ? 'danger' : ''}`} onClick={() => onAction({ action, row })}>{actions[action]}</button>
  ))
}

function OrderDetails({ id, back, onClose, onAction, allowed }: {
  back: ReactNode
  allowed: (action: Action) => boolean; id: Id; onClose: () => void; onAction: (pending: OrderAction) => void }) {
  const load = useCallback((signal: AbortSignal) => api<Order>(`/order/details/${encodeURIComponent(id)}`, { signal }), [id])
  // 订单明细与状态时间线分开请求，历史服务暂不可用时仍可查看订单。
  const loadTimeline = useCallback((signal: AbortSignal) => api<{ eventType: string; occurredAt: string }[]>(`/order/timeline/${encodeURIComponent(id)}`, { signal }), [id])
  const details = useResource(load)
  const timeline = useResource(loadTimeline)
  const row = details.data
  return (
    <Modal drawer title="订单详情" onClose={onClose}>
      <div className="form">
        {back}
        {details.loading && <p className="life-loading" role="status">正在加载…</p>}
        <ErrorNotice message={details.error} retry={details.reload} />
        {row && <>
          <dl className="detail-grid">
            <div><dt>订单号</dt><dd><CopyId value={row.number} /></dd></div>
            <div><dt>状态</dt><dd><OrderStatus status={row.status} /></dd></div>
            <div><dt>收货人</dt><dd>{row.consignee || '—'}</dd></div>
            <div><dt>手机号</dt><dd>{row.phone || '—'}</dd></div>
            <div><dt>下单时间</dt><dd>{dateText(row.orderTime)}</dd></div>
            <div><dt>预计送达</dt><dd>{dateText(row.estimatedDeliveryTime)}</dd></div>
            <div><dt>支付时间</dt><dd>{dateText(row.checkoutTime)}</dd></div>
            <div><dt>送达时间</dt><dd>{dateText(row.deliveryTime)}</dd></div>
            <div><dt>配送地址</dt><dd>{row.address || '—'}</dd></div>
            <div><dt>餐具</dt><dd>{row.tablewareStatus === 1 ? '按餐量提供' : row.tablewareNumber ?? '—'}</dd></div>
            <div><dt>备注</dt><dd>{row.remark || '—'}</dd></div>
            {row.cancelReason && <div><dt>取消原因</dt><dd>{row.cancelReason}</dd></div>}
            {row.rejectionReason && <div><dt>拒单原因</dt><dd>{row.rejectionReason}</dd></div>}
          </dl>
          {row.orderDetailList?.length ? <Table headers={['菜品或套餐', '数量', '单价']}>
            {row.orderDetailList.map((item) => <tr key={item.id}><td>{item.name}{item.dishFlavor && <small className="muted"> {item.dishFlavor}</small>}</td><td>{item.number}</td><td>{money(item.amount)}</td></tr>)}
          </Table> : row.orderDishes && <p>{row.orderDishes}</p>}
          {timeline.data?.length ? <>
            <h3>订单进度</h3>
            <ol>{timeline.data.map((event) => <li key={event.eventType}>
              {eventLabels[event.eventType] ?? '状态更新'} · <time>{dateText(event.occurredAt)}</time>
            </li>)}</ol>
          </> : null}
          <div className="section-heading"><span>{row.fees
            ? `配送费 ${money(row.fees.delivery / 100)} · 打包费 ${money(row.fees.packing / 100)} · 优惠 ${money(row.fees.discount / 100)}`
            : `打包费 ${money(row.packAmount)}`}</span><strong>实收 {money(row.amount)}</strong></div>
          <div className="row-actions"><OrderButtons allowed={allowed} row={row} onAction={onAction} /></div>
        </>}
      </div>
    </Modal>
  )
}

function OrderConfirmation({ row, action, onClose, onDone }: OrderAction & { onClose: () => void; onDone: () => void }) {
  const operation = useOperation()
  const label = actions[action]
  if (action !== 'cancel' && action !== 'rejection') {
    const delivery = action === 'delivery' || action === 'complete'
    return <Confirm
      title={`${label}订单`}
      detail={action === 'delivery' ? `确认自行配送订单 ${row.number}？已有骑手任务将同步解除。` : `确认${label}订单 ${row.number}？`}
      action={() => api(`/order/${action}${delivery ? '/' + encodeURIComponent(row.id) : ''}`, { method: 'PUT', body: delivery ? undefined : { id: row.id } })}
      onClose={onClose}
      onDone={onDone}
    />
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const reason = String(new FormData(event.currentTarget).get('reason')).trim()
    void operation.run(async () => {
      if (!reason) throw new Error(orderReasonRequired(label))
      await api(`/order/${action}`, { method: 'PUT', body: { id: row.id, [action === 'cancel' ? 'cancelReason' : 'rejectionReason']: reason } })
    }, onDone)
  }

  return (
    <Modal title={`${label}订单`} onClose={onClose} busy={operation.busy}>
      <form className="form" onSubmit={submit}>
        <p>订单 {row.number}</p>
        <Field label={`${label}原因`}><textarea name="reason" required rows={3} maxLength={255} disabled={operation.busy} /></Field>
        <ErrorNotice message={operation.error} />
        <FormActions onClose={onClose} busy={operation.busy} label={`确认${label}`} />
      </form>
    </Modal>
  )
}
