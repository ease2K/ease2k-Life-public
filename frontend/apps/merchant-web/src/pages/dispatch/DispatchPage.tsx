import { useEffect, useState } from 'react'
import { api } from '../../api'
import { ErrorNotice, Field, Modal, Table, useOperation, useResource } from '../../components/common/ui'

type Profile = { district: string; online: boolean; capacity: number }
type Staff = Partial<Profile> & { id: number; name: string; username: string; status: number; active?: number }
type Task = {
  id: number; number: string; state: string; revision: number; district: string; riderId?: number; name?: string
  address?: string; phone?: string; consignee?: string; seconds?: number
}
type Board = {
  tasks: Task[]; staff: Staff[]
  logs: { id: number; riderId?: number; time: string; action: string }[]
}
type Desk = { profile?: Profile; tasks?: Task[] }
const path = '/dispatch'
const loadBoard = (signal: AbortSignal) => api<Board>(path, { signal })
const loadDesk = (signal: AbortSignal) => api<Desk>(path + '/mine', { signal })
const states: Record<string, string> = { WAITING: '待派单', OFFERED: '待骑手接单', ACCEPTED: '待取餐', PICKED: '配送中' }
const events: Record<string, string> = {
  CONFIRM: '商家已接单', AUTO: '自动派单', MANUAL: '手动指派', TIMEOUT: '接单超时', REJECT: '骑手拒单',
  ACCEPT: '骑手接单', PICKUP: '已取餐', SELF: '商家自送', DONE: '已送达', CANCEL: '已取消',
}

// 指派时提交打开弹窗时的版本，避免覆盖其他窗口刚完成的接单或取餐。
export function Dispatch() {
  const board = useResource(loadBoard)
  const [editing, edit] = useState<Staff>()
  const [task, choose] = useState<Task>()
  const operation = useOperation()
  const [notice, setNotice] = useState('')
  const staff = board.data?.staff ?? []
  const close = () => { edit(undefined); choose(undefined) }
  function save(url: string, body?: object) {
    void operation.run(() => api(url, { method: 'PUT', body }), () => {
      close()
      setNotice('已更新配送安排。')
      board.reload()
    })
  }
  const available = staff.filter(s => s.online && s.status && s.id !== task?.riderId &&
    Number(s.active) < Number(s.capacity) && (!s.district || s.district === task?.district))
  return <section className="panel directory-list">
    <div className="section-heading">
      <h3>配送任务 · {board.data?.tasks.length ?? 0}</h3>
      <button className="text-button" disabled={board.loading} onClick={board.reload}>刷新</button>
    </div>
    <p className="muted">接单后自动匹配在线骑手，2 分钟未响应会重派。商家自送请在订单管理中操作。</p>
    <ErrorNotice message={board.error} retry={board.reload} />
    {notice && <p role="status" className="life-success">{notice}</p>}
    <Table headers={['订单号', '区县', '骑手', '进度', '操作']}>
      {board.data?.tasks.map(row => <tr key={row.id}>
        <td><a href={'#/order?orderId=' + row.id}>{row.number}</a></td>
        <td>{row.district || '未指定'}</td><td>{row.name || '—'}</td><td>{states[row.state]}</td>
        <td>{row.state !== 'PICKED' && <button className="text-button" onClick={() => choose(row)}>
          {row.riderId ? '转派' : '指派'}</button>}</td>
      </tr>)}
    </Table>
    <h3>骑手管理</h3>
    <p className="muted">从本店员工中设置骑手。保存后骑手需在工作台上线，已有员工权限保持不变。</p>
    <Table headers={['员工', '配送区县', '接单量 / 容量', '状态', '操作']}>
      {staff.map(row => <tr key={row.id}>
        <td>{row.name} · {row.username}</td><td>{row.capacity ? row.district || '不限' : '—'}</td>
        <td>{row.capacity ? row.active + ' / ' + row.capacity : '—'}</td>
        <td>{!row.status ? '账号停用' : !row.capacity ? '未设置' : row.online ? '在线' : '离线'}</td>
        <td><button className="text-button" disabled={!!row.active || (!row.status && !row.capacity)}
          onClick={() => edit(row)}>{row.capacity ? '调整' : '设为骑手'}</button></td>
      </tr>)}
    </Table>
    <h3>最近派单记录</h3>
    <Table headers={['时间', '订单编号', '操作', '骑手']}>
      {board.data?.logs.map((log, i) => <tr key={i}>
        <td>{log.time}</td><td>{log.id}</td><td>{events[log.action]}</td>
        <td>{staff.find(s => s.id === log.riderId)?.name ?? log.riderId ?? '—'}</td>
      </tr>)}
    </Table>
    {editing && <Modal title={editing.name + ' · 配送设置'} busy={operation.busy} onClose={close}>
      <form className="form" onSubmit={e => {
        e.preventDefault()
        const form = new FormData(e.currentTarget)
        save(path + '/riders/' + editing.id, { district: form.get('district'), capacity: Number(form.get('capacity')) })
      }}>
        <Field label="六位区县编码（留空不限）"><input name="district" pattern="[0-9]{6}" defaultValue={editing.district} /></Field>
        <Field label="同时接单上限（1 至 10）"><input type="number" name="capacity" min="1" max="10" required defaultValue={editing.capacity ?? 3} /></Field>
        <ErrorNotice message={operation.error} />
        <div className="form-actions">
          {editing.capacity && <button type="button" className="text-button danger" disabled={operation.busy}
            onClick={() => save(path + '/riders/' + editing.id, { district: '', capacity: 0 })}>移除骑手资格</button>}
          <button className="button primary" disabled={operation.busy || !editing.status}>保存</button>
        </div>
      </form>
    </Modal>}
    {task && <Modal title={'指派订单 ' + task.number} onClose={close} busy={operation.busy}>
      <p>仅显示区域匹配且有空余运力的其他在线骑手。</p>
      {!available.length && <p>暂无可指派骑手，请稍后刷新。</p>}
      {available.map(s => <button key={s.id} className="button" disabled={operation.busy}
        onClick={() => save(path + '/' + task.id + '/assign?revision=' + task.revision + '&rider=' + s.id)}>
        {s.name} · {s.active}/{s.capacity}</button>)}
      <ErrorNotice message={operation.error} />
    </Modal>}
  </section>
}

// 可见时定期拉取新派单，避免跨账号保存地址与电话。
export function RiderDesk() {
  const desk = useResource(loadDesk)
  const operation = useOperation()
  const profile = desk.data?.profile
  const tasks = desk.data?.tasks ?? []
  useEffect(() => {
    if (operation.busy || desk.loading) return
    const timer = setTimeout(() => { if (!document.hidden) desk.reload() }, 10000)
    const refresh = () => { if (!document.hidden) desk.reload() }
    document.addEventListener('visibilitychange', refresh)
    return () => { clearTimeout(timer); document.removeEventListener('visibilitychange', refresh) }
  }, [desk.reload, desk.loading, operation.busy])
  function send(suffix: string) {
    void operation.run(() => api(path + '/mine' + suffix, { method: 'PUT' }), desk.reload)
  }
  return <section className="panel directory-list">
    <div className="section-heading"><h3>我的配送</h3>
      <button className="text-button" onClick={desk.reload} disabled={desk.loading || operation.busy}>刷新</button></div>
    <ErrorNotice message={desk.error || operation.error} retry={desk.reload} />
    {profile && <>
      <div className="section-heading">
        <strong>{profile.online ? '在线' : '离线'} · {profile.district || '不限区县'} · {tasks.length}/{profile.capacity} 单</strong>
        <button className="button primary" disabled={operation.busy || tasks.length > 0}
          onClick={() => send('?online=' + !profile.online)}>{profile.online ? '下线' : '上线接单'}</button>
      </div>
      {!tasks.length && <p className="muted">{profile.online ? '等待派单，每 10 秒刷新。' : '上线后可接收本店配送任务。'}</p>}
      {tasks.map(row => {
        const act = (code: string) => send('/' + row.id + '?revision=' + row.revision + '&action=' + code)
        return <article className="panel" key={row.id}>
          <h3>{states[row.state]} · {row.number}</h3>
          {row.state === 'OFFERED' ? <p>区县 {row.district || '未指定'} · 刷新时剩余 {Math.max(0, row.seconds ?? 0)} 秒</p>
            : <p>{row.address}<br />{row.consignee} · {row.phone}</p>}
          <div className="row-actions">
            {row.state === 'OFFERED' && <button className="text-button danger" disabled={operation.busy} onClick={() => act('REJECT')}>拒单</button>}
            <button className="button primary" disabled={operation.busy}
              onClick={() => act(row.state === 'OFFERED' ? 'ACCEPT' : row.state === 'ACCEPTED' ? 'PICKUP' : 'DELIVER')}>
              {row.state === 'OFFERED' ? '接单' : row.state === 'ACCEPTED' ? '确认取餐' : '确认送达'}</button>
          </div>
        </article>
      })}
    </>}
  </section>
}
