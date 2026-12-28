import { LoadingRows, useViewState } from '@life/admin-ui'
import { useEffect, useRef, useState } from 'react'
import { RefreshCw, Search } from 'lucide-react'
import { api, message, reviewUsersPath } from './platform'

type User = {
  id: number; nickname: string; maskedEmail: string; createdAt: string
  blogs: number; comments: number; reported: number; pending: number; banned: number; revision: number
}
type Directory = { items: User[]; hasMore: boolean }

export default function ReviewUsers() {
  const [selected, select] = useState<User>()
  const [notice, setNotice] = useState('')
  // 只在当前登录界面记住已提交条件，返回时重新查询，避免沿用处理前的举报数量。
  const [filters, setFilters] = useViewState('users:filters', { keyword: '', reportedOnly: false, banned: '' })
  const [page, setPage] = useViewState('users:page', 1)
  const [version, refresh] = useState(0)
  const [data, setData] = useState<Directory>()
  const [error, setError] = useState('')
  const path = reviewUsersPath(filters.keyword, filters.reportedOnly, page, filters.banned)

  useEffect(() => {
    // 切换筛选后丢弃旧响应，避免显示上一批用户的举报数量。
    const request = new AbortController()
    setData(undefined)
    setError('')
    api<Directory>({ path, signal: request.signal }).then(result => {
      if (request.signal.aborted) return
      if (!result.items.length && page > 1) setPage(page - 1)
      else setData(result)
    }).catch(reason => {
      if (!request.signal.aborted) setError(message(reason))
    })
    return () => request.abort()
  }, [path, page, version])

  return <>
    <form className="filters" onSubmit={event => {
      event.preventDefault()
      const input = new FormData(event.currentTarget)
      setFilters({ keyword: String(input.get('keyword')), reportedOnly: input.get('reported') === 'yes',
        banned: String(input.get('banned')) })
      setPage(1)
      refresh(v => v + 1)
    }}>
      <label>搜索用户<input name="keyword" defaultValue={filters.keyword} maxLength={64} placeholder="昵称或用户编号" /></label>
      <label>账号状态<select name="banned" defaultValue={filters.banned}>
        <option value="">全部状态</option><option value="false">正常</option><option value="true">已封禁</option>
      </select></label>
      <label>举报筛选<select name="reported" defaultValue={filters.reportedOnly ? 'yes' : 'all'}>
        <option value="all">全部用户</option><option value="yes">有待处理举报</option>
      </select></label>
      <button className="primary"><Search size={16} />查询</button>
      <button type="button" onClick={() => refresh(v => v + 1)}><RefreshCw size={16} />刷新</button>
    </form>
    <p className="policy">评论数不含作者已删除的内容。被举报的评论仍待审核，不能据此认定用户违规。</p>
    {notice && <p className="life-success" role="status">{notice}</p>}
    {error ? <p className="life-error" role="alert">{error}</p> : !data ? <LoadingRows /> :
      !data.items.length ? <p className="life-empty">暂无匹配用户</p> : <>
        {data.items.map(user => <article key={user.id} className="review-row">
          <div><small>#{user.id}　{user.createdAt} 注册</small>
            <strong>{user.nickname || '未设置昵称'}</strong>{user.maskedEmail}</div>
          <div><small>笔记 {user.blogs} · 评论 {user.comments}</small>
            <strong>{user.banned ? '已封禁' : '正常'}</strong>
            {user.reported > 0 && <small>{user.reported} 条评论被举报 · <a href="#/comments?reported">查看全站被举报评论</a></small>}
            {user.pending > 0 && <a className="link" href={'#/reports?author=' + user.id}>{user.pending} 份待处理举报</a>}
            <button className="link" onClick={() => select(user)}>账号管理</button></div>
        </article>)}
        <footer><button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</button>
          第 {page} 页<button disabled={!data.hasMore} onClick={() => setPage(page + 1)}>下一页</button></footer>
      </>}
    {selected && <Account user={selected} close={() => select(undefined)} done={() => {
      setNotice('用户 #' + selected.id + (selected.banned ? ' 已解封' : ' 已封禁'))
      select(undefined)
      refresh(v => v + 1)
    }} />}
  </>
}

type Entry = { actorId: number; banned: number; reason: string; createdAt: string }

function Account({ user, close, done }: { user: User; close: () => void; done: () => void }) {
  const modal = useRef<HTMLDialogElement>(null)
  const [logs, setLogs] = useState<Entry[]>()
  const [error, fail] = useState('')
  const [busy, setBusy] = useState(false)
  const path = '/platform/review-users/' + user.id
  useEffect(() => {
    modal.current?.showModal()
    const request = new AbortController()
    api<Entry[]>({ path: path + '/history', signal: request.signal }).then(setLogs)
      .catch(e => { if (!request.signal.aborted) fail(message(e)) })
    return () => request.abort()
  }, [path])
  const action = user.banned ? '解封' : '封禁'
  return <dialog className="editor" ref={modal} aria-labelledby="account-title"
    onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <form onSubmit={async event => {
      event.preventDefault()
      const reason = String(new FormData(event.currentTarget).get('reason')).trim()
      if (!reason || busy) return fail('请填写处理原因')
      setBusy(true)
      try {
        await api({ path, method: 'PUT', body: { revision: user.revision, banned: !user.banned, reason } })
        done()
      } catch (e) { fail(message(e)) } finally { setBusy(false) }
    }}>
      <div><h2 id="account-title">{user.nickname} · #{user.id}</h2>
        <p>{user.banned ? '解封后需重新登录，旧令牌不会恢复。' : '封禁后该用户将无法登录点评，已登录设备的点评访问权限也将失效。'}</p>
        <small>已有内容的展示状态不随账号变更。</small></div>
      <details><summary>最近处理记录（{logs?.length ?? '…'}）</summary>
        {logs?.map((row, i) => <p key={i}><small>{row.createdAt}　操作人 #{row.actorId}</small>
          {row.banned ? '封禁' : '解封'} · {row.reason}</p>)}</details>
      <label>{action}原因<textarea name="reason" maxLength={300} rows={3} required disabled={busy} /></label>
      {error && <p role="alert" className="life-error">{error}</p>}
      <div className="actions"><button type="button" disabled={busy} onClick={close}>取消</button>
        <button className={user.banned ? 'primary' : 'stop'} disabled={busy || !logs}>确认{action}</button></div>
    </form>
  </dialog>
}
