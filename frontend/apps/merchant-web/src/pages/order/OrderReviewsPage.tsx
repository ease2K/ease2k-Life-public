import { orderLink } from './order-links'
import { useState } from 'react'
import type { OrderReview } from '@life/shared-types'
import { api } from '../../api'
import { ErrorNotice, Field, FormActions, Modal, PageState, Pagination, Table, useOperation, usePage } from '../../components/common/ui'

type Entry = OrderReview & { orderId: string; number: string }

// 只读岗位可查评价，处理订单的员工可代表本店公开回复。
export default function OrderReviews({ canReply }: { canReply: boolean }) {
  const list = usePage<Entry>('/order-reviews', {}, 'page', true)
  const [selected, setSelected] = useState<Entry>()
  const [notice, setNotice] = useState('')
  return <section className="panel directory-list">
    <div className="section-heading">
      <h3>已购评价</h3>
      <button className="text-button" disabled={list.loading} onClick={list.reload}>刷新</button>
    </div>
    {notice && <p role="status" className="life-success">{notice}</p>}
    <Table headers={['订单号', '评价时间', '评分', '顾客评价', '商家回复']}>
      {list.data?.records.map(row => <tr key={row.orderId}>
        <td><a href={orderLink(row.orderId, '/reviews')}>{row.number}</a></td>
        <td>{row.createdAt}</td><td>{row.rating} 星</td>
        <td><p style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', minWidth: '12em', maxWidth: '30em' }}>{row.content}</p></td>
        <td>{row.reply ? <>
          <p style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', minWidth: '12em', maxWidth: '30em' }}>{row.reply}</p>
          <small className="muted">{row.repliedAt}</small>
        </> : canReply ? <button className="button primary" onClick={() => { setNotice(''); setSelected(row) }}>回复</button> : '待回复'}</td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} emptyText="本店暂无订单评价" />
    {list.data && <Pagination {...list} total={list.data.total} />}
    {selected && canReply && <Reply row={selected} close={() => setSelected(undefined)} done={() => {
      setSelected(undefined)
      setNotice('已公开回复订单 ' + selected.number + ' 的评价。')
      list.reload()
    }} />}
  </section>
}

function Reply({ row, close, done }: { row: Entry; close: () => void; done: () => void }) {
  const operation = useOperation()
  const [content, setContent] = useState('')
  return <Modal title="回复订单评价" busy={operation.busy} onClose={close}>
    <form className="form" onSubmit={event => {
      event.preventDefault()
      if (!content.trim()) return
      void operation.run(() => api(`/order-reviews/${row.orderId}/reply`, {
        method: 'POST', body: { content: content.trim() },
      }), done)
    }}>
      <p style={{ overflowWrap: 'anywhere' }}>{row.rating} 星 · {row.content}</p>
      <Field label="商家回复"><textarea required rows={4} maxLength={300} value={content}
        disabled={operation.busy} onChange={event => setContent(event.target.value)} /></Field>
      <p className="muted">回复将公开展示，只能发布一次。请勿填写顾客姓名、电话或地址。{content.length}/300</p>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={close} busy={operation.busy} disabled={!content.trim()} label="公开回复" />
    </form>
  </Modal>
}
