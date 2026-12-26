import { useCallback, useState } from 'react'
import { api } from '../api'
import { ErrorNotice, Field, Modal, PageState, Table, useOperation, useResource } from '../components/common/ui'

type Order = {
  id: string; title: string; status: number; payAmount: number; actualAmount: number
  createTime: string; expireTime?: string; useTime?: string; employeeId?: number
  refundReason?: string; cancelReason?: string; payTime?: string; refundTime?: string
}
const root = '/voucher-orders'
const states = ['', '待支付', '待核销', '已核销', '已取消', '退款中', '已退款']
const money = (n: number) => n == null ? '—' : '¥' + (n / 100).toFixed(2)

// 输入作为字符串传递，避免丢失前导零。预览后锁定凭证，确认时同时核对订单号。
export default function VoucherOrders() {
  const [code, input] = useState('')
  const [preview, show] = useState<Order>()
  const [selected, select] = useState<Order>()
  const [records, filter] = useState(false)
  const [page, go] = useState(1)
  const [notice, notify] = useState('')
  const action = useOperation()
  const list = useResource(useCallback((signal: AbortSignal) =>
    api<{ items: Order[]; hasMore: boolean }>(root + (records ? '/records' : ''), { query: { page }, signal }), [page, records]))

  return <div className="grid">
    <section className="panel">
      <h3>到店核销</h3>
      <form className="form" onSubmit={event => {
        event.preventDefault()
        notify('')
        void action.run(async () => show(await api<Order>(root + '/preview', { method: 'POST', body: { code } })))
      }}>
        <Field label="顾客核销码"><input required type="text" inputMode="numeric" autoComplete="off"
          placeholder="输入顾客出示的 10 位数字" pattern="[0-9]{10}" maxLength={10} value={code}
          disabled={action.busy || !!preview} onChange={event => input(event.target.value.replace(/\D/g, ''))} /></Field>
        <button className="button primary" disabled={action.busy || code.length !== 10}>预览到店券</button>
        {!preview && <ErrorNotice message={action.error} />}
        {notice && <p role="status" className="life-success">{notice}</p>}
      </form>
    </section>
    <section className="panel directory-list">
      <div className="section-heading"><h3>{records ? '核销记录' : '本店到店券订单'}</h3>
        <button className="button" onClick={() => { filter(!records); go(1) }}>{records ? '全部订单' : '只看核销记录'}</button>
        <button className="text-button" onClick={list.reload}>刷新</button>
      </div>
      <Table headers={['订单号', '到店券', '售价', '状态', '下单时间', '核销时间', '核销员工编号', '操作']}>
        {list.data?.items.map(row => <tr key={row.id}>
          <td>{row.id}</td><td>{row.title}</td><td>{money(row.payAmount)}</td><td>{states[row.status]}</td>
          <td>{row.createTime}</td><td>{row.useTime ?? '—'}</td><td>{row.employeeId ?? '—'}</td>
          <td><button className="text-button" disabled={action.busy} onClick={() =>
            void action.run(async () => select(await api<Order>(root + '/' + row.id)))}>详情</button></td>
        </tr>)}
      </Table>
      <PageState {...list} total={list.data?.items.length} emptyText="暂无符合条件的订单" />
      <div className="form-actions">
        <button className="button" disabled={page === 1} onClick={() => go(page-1)}>上一页</button>
        第 {page} 页
        <button className="button" disabled={!list.data?.hasMore} onClick={() => go(page+1)}>下一页</button>
      </div>
    </section>
    {preview && <Modal title="确认到店核销" busy={action.busy} onClose={() => show(undefined)}>
      <div className="form">
        <h3>{preview.title} · 抵 {money(preview.actualAmount)}</h3>
        <p>订单号 {preview.id} · 实付 {money(preview.payAmount)}</p>
        <p>有效期至 {preview.expireTime}。请核对券面，核销后无法退款。</p>
        <ErrorNotice message={action.error} />
        <button className="button primary" disabled={action.busy} onClick={() => void action.run(
          () => api(root + '/verify', { method: 'POST', body: { code, id: preview.id } }),
          () => { notify('订单 ' + preview.id + ' 核销成功'); input(''); show(undefined); go(1); list.reload() }
        )}>确认核销</button>
      </div>
    </Modal>}
    {selected && <Modal title="到店券订单详情" busy={false} onClose={() => select(undefined)}>
      <div className="form">
        <h3>{selected.title} · {states[selected.status]}</h3>
        <p>{selected.id} · 售价 {money(selected.payAmount)} · 面值 {money(selected.actualAmount)}</p>
        <p>下单 {selected.createTime}</p>
        {selected.payTime && <p>支付 {selected.payTime}</p>}
        {selected.expireTime && <p>到期 {selected.expireTime}</p>}
        {selected.useTime && <p>核销 {selected.useTime}</p>}
        <p>{selected.cancelReason || selected.refundReason} {selected.refundTime}</p>
      </div>
    </Modal>}
  </div>
}
