import { useState } from 'react'
import { api } from '../../api'
import { dateText, ErrorNotice, Field, FormActions, Modal, PageState, Pagination, Status, Table, useOperation, usePage } from '../../components/common/ui'
import { InitialPasswordDialog } from '../employee/EmployeesPage'

const path = '/platform/applications'
const states = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回', CLOSED: '其他渠道已开通' }
type Entry = {
  id: number; shopId: number; shopName: string; address: string; state: keyof typeof states
  contact: string; phone: string; statement: string; createdAt: string; reviewedAt?: string
  note?: string; username?: string; reviewerId?: number
}
type Credentials = { username: string; initialPassword: string }

// 列表只展示联系手机尾号，审核时才展开完整联系资料。
export default function Applications() {
  const list = usePage<Entry>(path, { state: 'PENDING' })
  const [selected, select] = useState<Entry>()
  const [created, setCreated] = useState<Credentials>()
  const [notice, setNotice] = useState('')
  return <section className="panel directory-list">
    <div className="toolbar">
      <Field label="申请状态"><select defaultValue="PENDING" onChange={e => list.filter({ state: e.target.value })}>
        {Object.entries(states).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        <option value="ALL">全部申请</option>
      </select></Field>
      <button className="button" disabled={list.loading} onClick={list.reload}>刷新</button>
    </div>
    {notice && <p className="life-success" role="status">{notice}</p>}
    <Table headers={['申请编号', '商铺与地址', '联系人', '申请时间', '状态', '处理记录']}>
      {list.data?.records.map(row => <tr key={row.id}>
        <td>#{row.id}</td>
        <td style={{ maxWidth: '20em', overflowWrap: 'anywhere', whiteSpace: 'normal' }}>
          <strong>{row.shopName} · #{row.shopId}</strong><p className="muted">{row.address}</p>
        </td>
        <td>{row.contact}<p className="muted">尾号 {row.phone.slice(-4)}</p></td>
        <td>{dateText(row.createdAt)}</td>
        <td><Status active={row.state === 'APPROVED'} pending={row.state === 'PENDING'}>{states[row.state]}</Status></td>
        <td style={{ maxWidth: '20em', overflowWrap: 'anywhere', whiteSpace: 'pre-wrap' }}>
          {row.state === 'PENDING' ? <button className="button primary" onClick={() => { setNotice(''); select(row) }}>审核</button>
            : <>{row.username && <p>店长账号 {row.username}</p>}{row.note || '—'}
              {row.reviewerId && <p className="muted">审核人 #{row.reviewerId} · {dateText(row.reviewedAt)}</p>}</>}
        </td>
      </tr>)}
    </Table>
    <PageState {...list} total={list.data?.total} emptyText="暂无符合条件的入驻申请" />
    {list.data && <Pagination {...list} total={list.data.total} />}
    {selected && <Review row={selected} close={() => select(undefined)} done={credentials => {
      select(undefined)
      if (credentials) setCreated(credentials)
      else setNotice('已驳回「' + selected.shopName + '」的申请，申请人可查看原因。')
      list.reload()
    }} />}
    {created && <InitialPasswordDialog title="外卖已开通，请向核实后的店长交付账号" {...created} onClose={() => setCreated(undefined)} />}
  </section>
}

function Review({ row, close, done }: { row: Entry; close: () => void; done: (credentials?: Credentials) => void }) {
  const operation = useOperation()
  const [decision, decide] = useState('')
  const [note, setNote] = useState('')
  const approve = decision === 'APPROVE'
  return <Modal title={'入驻审核 · #' + row.id} onClose={close} busy={operation.busy}>
    <form className="form" style={{ overflowWrap: 'anywhere' }} onSubmit={event => {
      event.preventDefault()
      const values = new FormData(event.currentTarget)
      const username = approve ? String(values.get('username')).trim() : undefined
      void operation.run(async () => {
        const result = await api<{ initialPassword: string }>(path + '/' + row.id + '/decision', {
          method: 'POST', body: { decision, note: note.trim(), username },
        })
        // 初始密码只传给一次性弹窗，关闭后即从页面状态中清除。
        done(username ? { username, initialPassword: result.initialPassword } : undefined)
      })
    }}>
      <div><strong>{row.shopName} · #{row.shopId}</strong><p>{row.address}</p></div>
      <div><strong>{row.contact} · {row.phone}</strong><p style={{ whiteSpace: 'pre-wrap' }}>{row.statement}</p></div>
      <Field label="审核结果"><select required disabled={operation.busy} value={decision} onChange={e => decide(e.target.value)}>
        <option value="">请选择</option><option value="APPROVE">通过并开通外卖</option><option value="REJECT">驳回申请</option>
      </select></Field>
      {approve && <>
        <Field label="店长账号"><input name="username" required autoComplete="off" disabled={operation.busy}
          minLength={4} maxLength={20} pattern="[A-Za-z][A-Za-z0-9_]{3,19}" placeholder="字母开头，4 至 20 位字母、数字或下划线" /></Field>
        <label><input type="checkbox" required disabled={operation.busy} /> 已通过独立渠道核实经营权及账号接收人</label>
        <p className="muted">通过后立即创建店长账号，同店其他待审申请将关闭。初始密码仅展示一次。</p>
      </>}
      <Field label="审核意见（申请人可见）"><textarea required rows={3} maxLength={300} disabled={operation.busy}
        placeholder="填写审核依据或需要补充的材料，不要填写密码" value={note} onChange={e => setNote(e.target.value)} /></Field>
      <ErrorNotice message={operation.error} />
      <FormActions onClose={close} busy={operation.busy} disabled={!decision || !note.trim()} label={approve ? '确认开通' : '提交审核结果'} />
    </form>
  </Modal>
}
