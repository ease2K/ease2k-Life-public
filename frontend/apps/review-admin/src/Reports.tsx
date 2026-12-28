import { LoadingRows, useViewState } from '@life/admin-ui'
import { useEffect, useRef, useState } from 'react'
import { RefreshCw, Search } from 'lucide-react'
import { api, message, reportsPath } from './platform'
import { Photo } from './Moderation'

const states = { PENDING: '待处理', DISMISSED: '已驳回', HIDDEN: '已隐藏' }
type Report = {
  id: number; kind: 'blogs' | 'comments'; targetId: number; blogId: number; authorId: number; reporterId: number
  reason: string; snapshot: string; images?: string; createdAt: string; deleted: number; state: keyof typeof states
  decision?: string; actorId?: number; decidedAt?: string
}
type Queue = { items: Report[]; hasMore: boolean }

export default function Reports({ author }: { author: string }) {
  const [filters, setFilters] = useViewState(author ? undefined : 'reports:filters', { author, state: 'PENDING' })
  const [page, setPage] = useViewState(author ? undefined : 'reports:page', 1)
  const [version, refresh] = useState(0)
  const [data, setData] = useState<Queue>()
  const [error, fail] = useState('')
  const [notice, notify] = useState('')
  const [selected, select] = useState<Report>()
  const path = reportsPath(filters.state, filters.author, page)
  useEffect(() => {
    const request = new AbortController()
    setData(undefined)
    fail('')
    api<Queue>({ path, signal: request.signal }).then(result => {
      if (request.signal.aborted) return
      if (!result.items.length && page > 1) setPage(page - 1)
      else setData(result)
    }).catch(e => { if (!request.signal.aborted) fail(message(e)) })
    return () => request.abort()
  }, [path, page, version])

  return <>
    {author && <a className="link" href="#/users">返回用户管理</a>}
    <form className="filters" onSubmit={event => {
      event.preventDefault()
      const input = new FormData(event.currentTarget)
      setFilters({ author: String(input.get('author')), state: String(input.get('state')) })
      setPage(1)
      notify('')
      refresh(v => v + 1)
    }}>
      <label>作者编号<input name="author" defaultValue={filters.author} placeholder="全部作者" inputMode="numeric"
        pattern="[1-9][0-9]*" maxLength={18} /></label>
      <label>处理状态<select name="state" defaultValue={filters.state}>{Object.entries(states).map(([id, name]) =>
        <option key={id} value={id}>{name}</option>)}</select></label>
      <button className="primary"><Search size={16} />查询</button>
      <button type="button" onClick={() => refresh(v => v + 1)}><RefreshCw size={16} />刷新</button>
    </form>
    <p className="policy">举报不会自动下架内容。隐藏后，同一内容的其他待处理举报也会结案。</p>
    {notice && <p className="life-success" role="status">{notice}</p>}
    {error ? <p className="life-error" role="alert">{error}</p> : !data ? <LoadingRows /> :
      !data.items.length ? <p className="life-empty">暂无匹配举报</p> : <>
        {data.items.map(row => <article key={row.id} className="review-row">
          <div><small>举报 #{row.id}　笔记 #{row.blogId} {row.kind === 'comments' && '· 评论 #' + row.targetId}
           　作者 #{row.authorId}　{row.createdAt}</small><strong>{row.reason}</strong><p>{row.snapshot}</p></div>
          <div><small>{states[row.state]}</small>
            <button className="link" onClick={() => select(row)}>{row.state === 'PENDING' ? '核查处理' : '查看记录'}</button>
          </div>
        </article>)}
        <footer><button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</button>
          第 {page} 页<button disabled={!data.hasMore} onClick={() => setPage(page + 1)}>下一页</button></footer>
      </>}
    {selected && <Decision row={selected} close={() => select(undefined)} done={() => {
      notify('举报 #' + selected.id + ' 已处理')
      select(undefined)
      refresh(v => v + 1)
    }} />}
  </>
}

function Decision({ row, close, done }: { row: Report; close: () => void; done: () => void }) {
  const modal = useRef<HTMLDialogElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, fail] = useState('')
  const [choice, choose] = useState('')
  const pending = row.state === 'PENDING'
  useEffect(() => { modal.current?.showModal() }, [])
  return <dialog className="editor" ref={modal} aria-labelledby="report-title"
    onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <form onSubmit={async event => {
      event.preventDefault()
      if (busy || !pending || !choice) return
      const reason = String(new FormData(event.currentTarget).get('reason')).trim()
      if (!reason) return fail('请填写处理原因')
      setBusy(true)
      try {
        await api({ path: '/platform/review-reports/' + row.id, method: 'PUT', body: { hide: choice === 'hide', reason } })
        done()
      } catch (e) { fail(message(e)) } finally { setBusy(false) }
    }}>
      <div><h2 id="report-title">举报 #{row.id} · {states[row.state]}</h2>
        <small>举报人 #{row.reporterId}　{row.createdAt}</small><p>{row.reason}</p>
        <small>作者 #{row.authorId} · {row.kind === 'blogs' ? '笔记' : '评论'} #{row.targetId} 举报时的内容</small>
        <p className="review-text">{row.snapshot}</p>
        {row.images?.split(',').map((path, i) => <Photo key={i} path={path} index={i} />)}
        {!!row.deleted && <p>作者已删除评论，无法再次隐藏。</p>}</div>
      {pending ? <>
        <label>处理决定<select required value={choice} disabled={busy} onChange={event => choose(event.target.value)}>
          <option value="">请选择</option><option value="dismiss">驳回本次举报</option>
          {!row.deleted && <option value="hide">隐藏内容并关闭相关举报</option>}
        </select></label>
        <label>处理原因<textarea name="reason" maxLength={300} rows={3} required disabled={busy} /></label>
      </> : <div><small>处理人 #{row.actorId}　{row.decidedAt}</small><p>{row.decision}</p></div>}
      {error && <p role="alert" className="life-error">{error}</p>}
      <div className="actions"><button type="button" disabled={busy} onClick={close}>关闭</button>
        {pending && <button className={choice === 'hide' ? 'stop' : 'primary'} disabled={busy || !choice}>
          {choice === 'hide' ? '确认隐藏' : '确认处理'}</button>}</div>
    </form>
  </dialog>
}
