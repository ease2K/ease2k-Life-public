import { CopyId } from '@life/admin-ui'
import { useCallback, useRef, useState } from 'react'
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

  const field = useRef<HTMLInputElement>(null)
  const [cursor, move] = useState(0)

  // 完整输入只触发只读预览，核销仍需核对订单并手动确认。
  function inspect(value: string) {
    if (value.length !== 10 || preview || action.busy) return
    notify('')
    void action.run(async () => show(await api<Order>(root + '/preview', { method: 'POST', body: { code: value } })))
  }

  function verified() {
    if (!preview) return
    notify(preview.title + ' · 抵 ' + money(preview.actualAmount) + ' · 实付 ' + money(preview.payAmount) + ' · 订单 ' + preview.id + ' 核销成功')
    input('')
    move(0)
    show(undefined)
    go(1)
    list.reload()
  }

  return <div className="voucher-desk">
    <section className="panel verify-panel">
      <h3>到店核销</h3>
      <form className="form" onSubmit={event => { event.preventDefault(); inspect(code) }}>
        <Field label="顾客核销码" controlId="verify-code">
          <div className="verify-code">
            <input id="verify-code" ref={field} required type="text" inputMode="numeric" autoComplete="off"
              aria-describedby="verify-hint" value={code} disabled={action.busy || !!preview}
              onSelect={event => move(event.currentTarget.selectionStart ?? 0)}
              onChange={event => {
                const value = event.target.value.replace(/\s/g, '')
                if (!/^\d{0,10}$/.test(value)) return
                input(value)
                move(value.length)
                notify('')
                if (value.length === 10) inspect(value)
              }} />
            {Array.from({ length: 10 }, (_, index) =>
              <span key={index} aria-hidden="true" className={index === cursor ? 'cursor' : ''}>{code[index]}</span>)}
          </div>
        </Field>
        <small id="verify-hint">输入或粘贴 10 位数字，核对券面后再确认核销。</small>
        <button className="button primary" disabled={action.busy || code.length !== 10}>
          {action.busy && !preview && code.length === 10 ? '正在读取券面…' : '预览到店券'}
        </button>
        {!preview && <ErrorNotice message={action.error} />}
        {notice && <div className="life-success" role="status">{notice}
          <button type="button" className="text-button" onClick={() => { notify(''); field.current?.focus() }}>继续核销</button>
        </div>}
      </form>
    </section>
    <section className="panel directory-list">
      <div className="section-heading"><h3>{records ? '核销记录' : '本店到店券订单'}</h3>
        <button className="button" onClick={() => { filter(!records); go(1) }}>{records ? '全部订单' : '只看核销记录'}</button>
        <button className="text-button" onClick={list.reload}>刷新</button>
      </div>
      <Table headers={['订单号', '到店券', '售价', '状态', '下单时间', '核销时间', '核销员工编号', '操作']}>
        {list.data?.items.map(row => <tr key={row.id}>
          <td><CopyId value={row.id} /></td><td>{row.title}</td><td>{money(row.payAmount)}</td><td>{states[row.status]}</td>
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
    {preview && <VerifyOrder preview={preview} code={code} verified={verified} close={failed => {
      show(undefined)
      if (failed) {
        // 核销结果不明确时丢弃旧凭证，下一次操作必须重新预览。
        input('')
        move(0)
        list.reload()
      }
    }} />}
    {selected && <Modal drawer title="到店券订单详情" busy={false} onClose={() => select(undefined)}>
      <div className="form">
        <h3>{selected.title} · {states[selected.status]}</h3>
        <p><CopyId value={selected.id} /> · 售价 {money(selected.payAmount)} · 面值 {money(selected.actualAmount)}</p>
        <p>下单 {selected.createTime}</p>
        {selected.payTime && <p>支付 {selected.payTime}</p>}
        {selected.expireTime && <p>到期 {selected.expireTime}</p>}
        {selected.useTime && <p>核销 {selected.useTime}</p>}
        <p>{selected.cancelReason || selected.refundReason} {selected.refundTime}</p>
      </div>
    </Modal>}
  </div>
}

// 确认动作与列表、预览分开，失败后只读核对订单，不自动重发核销请求。
function VerifyOrder({ preview, code, verified, close }: {
  preview: Order; code: string; verified: () => void; close: (failed: boolean) => void
}) {
  const verify = useOperation()
  return <Modal title="确认到店核销" busy={verify.busy} onClose={() => close(!!verify.error)}>
    <div className="form">
      <h3>{preview.title} · 抵 {money(preview.actualAmount)}</h3>
      <p>订单号 {preview.id} · 实付 {money(preview.payAmount)}</p>
      {verify.error ? <>
        <ErrorNotice message={verify.error} />
        <VerificationStatus id={preview.id} />
        <button className="button" onClick={() => close(true)}>关闭并清空核销码</button>
      </> : <>
        <p>有效期至 {preview.expireTime}。请核对券面，核销后无法退款。</p>
        <button className="button primary" disabled={verify.busy} onClick={() => void verify.run(
          () => api(root + '/verify', { method: 'POST', body: { code, id: preview.id } }),
          verified,
        )}>{verify.busy ? '正在核销…' : '确认核销'}</button>
      </>}
    </div>
  </Modal>
}

function VerificationStatus({ id }: { id: string }) {
  const result = useResource(useCallback((signal: AbortSignal) =>
    api<Order>(root + '/' + id, { signal }), [id]))
  const order = result.data
  // 只知道订单最终状态，无法据此判断是哪位员工完成了核销。
  return <>
    {result.loading ? <p role="status">正在核对本店订单状态…</p>
      : !order || order.id !== id || !states[order.status] ?
        <ErrorNotice message={result.error || '无法核对订单，请刷新状态。'} />
        : <p role="status">当前订单{states[order.status]}{order.useTime && ' · ' + order.useTime}。
          {order.status === 3 ? '请核对核销记录，避免重复交付。'
            : order.status === 2 ? '请稍后刷新核对，仍待核销时请重新预览顾客的有效码。' : '此订单不可核销。'}</p>}
    <button className="button" disabled={result.loading} onClick={result.reload}>刷新订单状态</button>
  </>
}
