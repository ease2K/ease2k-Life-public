import { spotlight } from '@life/shared-theme/spotlight'
import { useState, type FormEvent } from 'react'
import { Plus } from 'lucide-react'
import { api } from '../../api'
import { Confirm, ErrorNotice, Field, FormActions, Modal, PageState, Pagination, Status, Table,
  dateText, money, useOperation, usePage } from '../../components/common/ui'
import { percent } from '../../utils/performance-data'

const labels = {
  DRAFT: '草稿', SCHEDULED: '待开始', ACTIVE: '发放中', EXHAUSTED: '已领完',
  PAUSED: '已暂停', EXPIRED: '已过期', STOPPED: '已停止',
}
const actions = { publish: '发布', pause: '暂停', resume: '恢复', stop: '停止发放' }
type Action = keyof typeof actions
type Campaign = {
  id: number; title: string; status: keyof typeof labels; expected: string
  minimum: number; discount: number; starts: string; expires: string
  quantity?: number; budget?: number; capacity?: number
  claimed: number; redeemed: number; lockedCount: number; returnedCount: number; cost: number
}
const path = '/campaigns'
const yuan = (fen: number) => money(fen / 100)
const terms = (row: Campaign) => `满 ${yuan(row.minimum)} 减 ${yuan(row.discount)}`

// datetime-local 直接提交北京时间，避免浏览器所在时区改变活动有效期。
function beijing(days: number) {
  return new Date(Date.now() + (days * 24 + 8) * 3600_000).toISOString().slice(0, 16)
}

function Editor({ draft, close, done }: { draft?: Campaign; close: () => void; done: () => void }) {
  const operation = useOperation()
  const [discount, setDiscount] = useState(draft ? draft.discount / 100 : 0)
  const [quantity, setQuantity] = useState(draft?.quantity ?? 100)
  const [budget, setBudget] = useState(draft?.budget ? draft.budget / 100 : 0)
  const cents = (value: number) => Math.round(value * 100)
  const capacity = cents(discount) > 0 ? Math.min(quantity, Math.floor(cents(budget) / cents(discount))) : 0

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const input = {
      title: String(data.get('title')).trim(), minimum: cents(Number(data.get('minimum'))),
      discount: cents(discount), quantity, budget: cents(budget),
      starts: data.get('starts'), expires: data.get('expires'),
    }
    void operation.run(() => draft
      ? api(`${path}/${draft.id}`, { method: 'PUT', body: { input, expected: draft.expected } })
      : api(path, { method: 'POST', body: input }), done)
  }

  return <Modal title={draft ? '编辑活动草稿' : '新建外卖满减活动'} busy={operation.busy} onClose={close}>
    <form className="form" onSubmit={save}>
      <Field label="活动名称"><input name="title" required maxLength={40} placeholder="例如 工作日午餐券" defaultValue={draft?.title} /></Field>
      <div className="field-grid">
        <Field label="满多少元"><input name="minimum" type="number" required min="0.01" max="999999.99" step="0.01"
          defaultValue={draft && draft.minimum / 100} /></Field>
        <Field label="减多少元"><input type="number" required min="0.01" max="999999.99" step="0.01"
          defaultValue={draft && draft.discount / 100} onChange={e => setDiscount(Number(e.target.value))} /></Field>
        <Field label="发放上限（张）"><input type="number" required min="1" max="1000000" step="1"
          defaultValue={quantity} onChange={e => setQuantity(Number(e.target.value))} /></Field>
        <Field label="优惠预算（元）"><input type="number" required min="0.01" max="99999999.99" step="0.01"
          defaultValue={draft?.budget && draft.budget / 100} onChange={e => setBudget(Number(e.target.value))} /></Field>
        <Field label="开始时间（北京时间）"><input name="starts" type="datetime-local" required defaultValue={draft?.starts ?? beijing(0)} /></Field>
        <Field label="结束时间（北京时间）"><input name="expires" type="datetime-local" required defaultValue={draft?.expires ?? beijing(7)} /></Field>
      </div>
      <p className="muted" role="status">{capacity > 0
        ? `预计最多发放 ${capacity} 张，全部核销需 ${yuan(capacity * cents(discount))}。`
        : '发放数量受预算和张数共同限制。'}每人限领一张，发布后不能修改规则。</p>
      <ErrorNotice message={operation.error} />
      <FormActions busy={operation.busy} label="保存草稿" onClose={close} />
    </form>
  </Modal>
}

// 使用核销状态汇总净优惠，退回原用户的券仍占发放名额。
function Statistics({ row, close }: { row: Campaign; close: () => void }) {
  return <Modal title="活动效果" onClose={close}>
    <h3>{row.title} · {terms(row)}</h3>
    <dl className="metrics" {...spotlight}>
      <div><dt>已核销优惠</dt><dd>{yuan(row.cost)}</dd></div>
      <div><dt>预算</dt><dd>{row.budget == null ? '不限' : yuan(row.budget)}</dd></div>
      <div><dt>已发券面额合计</dt><dd>{yuan(row.claimed * row.discount)}</dd></div>
      <div><dt>已领取 / 可发总量</dt><dd>{row.claimed} / {row.capacity ?? '不限'}</dd></div>
      <div><dt>领取进度</dt><dd>{row.capacity ? percent(row.claimed, row.capacity) : '—'}</dd></div>
      <div><dt>张数上限</dt><dd>{row.quantity ?? '不限'}</dd></div>
      <div><dt>剩余预算（扣除已发券）</dt><dd>{row.budget == null ? '不限' : yuan(row.budget - row.claimed * row.discount)}</dd></div>
      <div><dt>已核销</dt><dd>{row.redeemed}</dd></div>
      <div><dt>核销率</dt><dd>{percent(row.redeemed, row.claimed)}</dd></div>
      <div><dt>订单锁定</dt><dd>{row.lockedCount}</dd></div>
      <div><dt>已退回</dt><dd>{row.returnedCount}</dd></div>
    </dl>
    <p className="muted">核销率按已核销张数除以已领张数计算。取消、拒单或超时退回的券保留给原用户，不占核销成本。</p>
  </Modal>
}

export default function Campaigns() {
  const list = usePage<Campaign>(path)
  const [editor, setEditor] = useState<Campaign | 'new'>()
  const [selected, setSelected] = useState<Campaign>()
  const [pending, setPending] = useState<{ row: Campaign; action: Action }>()
  const [notice, setNotice] = useState('')

  function finish(message: string) {
    if (editor === 'new') list.setPage(1)
    setEditor(undefined)
    setPending(undefined)
    setNotice(message)
    list.reload()
  }

  return <section className="panel directory-list">
    <div className="toolbar">
      <div><h2>外卖满减券</h2><p className="muted">活动时间按北京时间展示。暂停或停止发放后，已领券仍可在有效期内使用。</p></div>
      <div className="row-actions">
        <button className="text-button" disabled={list.loading} onClick={list.reload}>刷新</button>
        <button className="button primary" onClick={() => setEditor('new')}><Plus size={16} />新建活动</button>
      </div>
    </div>
    {notice && <p className="life-success" role="status">{notice}</p>}
    <Table headers={['活动 / 优惠', '有效期', '状态', '已领 / 可发总量', '核销率', '优惠成本', '操作']}>
      {list.data?.records.map(row => <tr key={row.id}>
        <td><strong>{row.title}</strong><br /><small className="muted">{terms(row)}</small></td>
        <td>{dateText(row.starts)}<br />至 {dateText(row.expires)}</td>
        <td><Status active={row.status === 'ACTIVE'} pending={row.status === 'SCHEDULED'}>{labels[row.status]}</Status></td>
        <td>{row.claimed} / {row.capacity ?? '不限'}</td><td>{percent(row.redeemed, row.claimed)}</td>
        <td>{yuan(row.cost)}</td>
        <td><div className="row-actions">
          {row.status === 'DRAFT' ? <>
            <button className="text-button" onClick={() => setEditor(row)}>编辑</button>
            <button className="text-button" onClick={() => setPending({ row, action: 'publish' })}>发布</button>
          </> : <button className="text-button" onClick={() => setSelected(row)}>效果</button>}
          {['ACTIVE', 'SCHEDULED', 'PAUSED'].includes(row.status) && <>
            <button className="text-button" onClick={() => setPending({ row, action: row.status === 'PAUSED' ? 'resume' : 'pause' })}>
              {row.status === 'PAUSED' ? '恢复' : '暂停'}
            </button>
            <button className="text-button danger" onClick={() => setPending({ row, action: 'stop' })}>停止发放</button>
          </>}
        </div></td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} emptyText="本店暂无外卖满减活动" />
    {list.data && <Pagination {...list} total={list.data.total} />}
    {editor && <Editor draft={editor === 'new' ? undefined : editor} close={() => setEditor(undefined)}
      done={() => finish('已保存草稿，请核对活动并发布。')} />}
    {selected && <Statistics row={selected} close={() => setSelected(undefined)} />}
    {pending && <Confirm title={actions[pending.action] + ' · ' + pending.row.title}
      detail={pending.action === 'publish'
        ? `${terms(pending.row)}，最多发放 ${pending.row.capacity} 张。发布后规则不能修改，确认发布？`
        : pending.action === 'resume' ? '恢复活动后，有效期内可继续领取剩余名额。'
        : (pending.action === 'stop' ? '停止后无法恢复。' : '暂停后可恢复发放。') + '已领券仍可正常使用。'}
      action={() => api(`${path}/${pending.row.id}/${pending.action}`, { method: 'POST', body: { expected: pending.row.expected } })}
      onClose={() => setPending(undefined)} onDone={() => finish(pending.row.title + ' · 已' + actions[pending.action])} />}
  </section>
}
