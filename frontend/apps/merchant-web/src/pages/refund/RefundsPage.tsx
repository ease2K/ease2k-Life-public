import { orderLink } from '../order/order-links'
import { useState } from 'react'
import { refundStates, type Refund } from '@life/shared-types'
import { api } from '../../api'
import { ErrorNotice, Field, FormActions, Modal, PageState, Pagination, Table, money, useOperation, usePage } from '../../components/common/ui'

type Entry = Refund & { orderId: string; number: string; shopId: number }

// 平台只查看已申诉的订单，店长只能处理待审核的本店订单。
export default function Refunds({ platform }: { platform: boolean }) {
  const path = platform ? '/platform/refunds' : '/refunds'
  const list = usePage<Entry>(path, {}, 'page', !platform)
  const [selected, select] = useState<Entry>()
  const [notice, setNotice] = useState('')
  return <section className="panel directory-list">
    <div className="section-heading">
      <h3>{platform ? '售后申诉' : '退款审核'}</h3>
      <button className="text-button" disabled={list.loading} onClick={list.reload}>刷新</button>
    </div>
    {notice && <p role="status" className="life-success">{notice}</p>}
    <Table headers={['订单号', '实付 / 申请', '申请原因', '处理记录', '状态']}>
      {list.data?.records.map(row => <tr key={row.orderId}>
        <td>{platform ? '门店 ' + row.shopId + ' · ' + row.number : <a href={orderLink(row.orderId, '/refunds')}>{row.number}</a>}
          <p className="muted">{row.createdAt}</p></td>
        <td>{money(Number(row.paid))} / {money(Number(row.amount))}</td>
        <td style={{ maxWidth: '22em', overflowWrap: 'anywhere', whiteSpace: 'pre-wrap' }}>{row.reason}</td>
        <td style={{ maxWidth: '24em', overflowWrap: 'anywhere', whiteSpace: 'pre-wrap' }}>
          {row.merchantNote && <p>商家 · {row.merchantAt} · {row.merchantNote}</p>}
          {row.appeal && <p>申诉 · {row.appealedAt} · {row.appeal}</p>}
          {row.platformNote && <p>平台 · {row.platformAt} · {row.platformNote}</p>}
        </td>
        <td>{row.state === (platform ? 'APPEALED' : 'PENDING')
          ? <button className="button primary" onClick={() => { setNotice(''); select(row) }}>{platform ? '裁决' : '审核'}</button>
          : refundStates[row.state]}</td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} emptyText={platform ? '暂无申诉' : '暂无退款申请'} />
    {list.data && <Pagination {...list} total={list.data.total} />}
    {selected && <Decision row={selected} path={path} close={() => select(undefined)} done={() => {
      setNotice('订单 ' + selected.number + ' 已处理。')
      select(undefined)
      list.reload()
    }} />}
  </section>
}

function Decision({ row, path, close, done }: { row: Entry; path: string; close: () => void; done: () => void }) {
  const operation = useOperation()
  const [decision, setDecision] = useState('')
  const [note, setNote] = useState('')
  return <Modal title={'处理订单 ' + row.number} onClose={close} busy={operation.busy}>
    <form className="form" onSubmit={event => {
      event.preventDefault()
      if (!decision || !note.trim()) return
      void operation.run(() => api(path + '/' + row.orderId + '/decision', {
        method: 'POST', body: { decision, note: note.trim() },
      }), done)
    }}>
      <p style={{ overflowWrap: 'anywhere' }}>申请 {money(Number(row.amount))} · {row.reason}</p>
      {row.appeal && <p style={{ overflowWrap: 'anywhere' }}>商家说明 · {row.merchantNote}<br />顾客申诉 · {row.appeal}</p>}
      <Field label="处理结果"><select required disabled={operation.busy} value={decision} onChange={e => setDecision(e.target.value)}>
        <option value="">请选择</option><option value="APPROVE">同意模拟退款</option><option value="REJECT">拒绝退款</option>
      </select></Field>
      <Field label="给顾客的说明"><textarea required rows={3} maxLength={300} disabled={operation.busy}
        value={note} onChange={e => setNote(e.target.value)} /></Field>
      <p className="muted">提交后不可修改。同意后立即按申请金额模拟退款，已完成订单不退券、不回补库存。</p>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={close} busy={operation.busy} disabled={!decision || !note.trim()}
        label={decision === 'APPROVE' ? '确认退款 ' + money(Number(row.amount)) : '提交结果'} />
    </form>
  </Modal>
}
