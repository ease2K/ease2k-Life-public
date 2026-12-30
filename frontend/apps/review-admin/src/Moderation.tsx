import { LoadingRows, useViewState } from '@life/admin-ui'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Search, RefreshCw } from 'lucide-react'
import { api, message } from './platform'
import { actions, applicant, labels, previewSource, queuePath, type Kind } from './moderation-data'

type Item = {
  id: number; blogId?: number; title: string; authorId?: number; shopId?: number; content: string
  merchantUsername?: string; merchantPhone?: string
  createdAt: string; state: number; parentId?: number; blogHidden: number; images?: string
}
type Log = { reviewerId: number; reason: string; oldStatus: number; newStatus: number; createdAt: string }
type Queue = { items: Item[]; hasMore: boolean }

export default function Moderation({ kind, reported }: { kind: Kind; reported: boolean }) {
  // 用户目录进入的是临时全站队列，不覆盖审核员原来的评论筛选与页码。
  // 新店审核与商铺管理使用不同的筛选条件，切换页面时分别恢复。
  const view = kind === 'shops' ? 'submissions' : kind
  const [filters, setFilters] = useViewState(reported ? undefined : view + ':filters',
    { state: reported ? '1' : kind === 'comments' ? '-1' : '2', keyword: '' })
  const [page, setPage] = useViewState(reported ? undefined : view + ':page', 1)
  const [version, refresh] = useState(0)
  const [queue, setQueue] = useState<Queue>()
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [item, select] = useState<Item>()
  const path = queuePath(kind, filters.state, filters.keyword, page)
  const comment = kind === 'comments'
  useEffect(() => {
    const request = new AbortController()
    setQueue(undefined)
    setError('')
    api<Queue>({ path, signal: request.signal }).then(result => {
      if (request.signal.aborted) return
      if (!result.items.length && page > 1) setPage(page - 1)
      else setQueue(result)
    }).catch(failure => {
      if (!request.signal.aborted) setError(message(failure))
    })
    return () => request.abort()
  }, [path, version, page])

  return <>
    {reported && <a className="link" href="#/users">返回用户管理</a>}
    <form className="filters" onSubmit={event => {
      event.preventDefault()
      const data = new FormData(event.currentTarget)
      setFilters({ state: String(data.get('state')), keyword: String(data.get('keyword')) })
      setPage(1)
      setNotice('')
      refresh(v => v + 1)
    }}>
      <label>搜索内容<input name="keyword" defaultValue={filters.keyword} maxLength={128} placeholder={kind === 'shops' ? '店名、地址或申请编号' : '标题、正文或编号'} /></label>
      <label>审核状态<select name="state" defaultValue={filters.state}><option value="-1">全部状态</option>
        {labels[kind].map((name, state) => name && <option key={name} value={state}>{name}</option>)}
      </select></label>
      <button className="primary"><Search size={16} />查询</button>
      <button type="button" onClick={() => refresh(v => v + 1)}><RefreshCw size={16} />刷新</button>
    </form>
    <p className="policy">{kind === 'shops' ? '通过后公开店铺并绑定申请人，外卖服务需另行申请。' : comment ? '状态指评论本身。笔记或楼层被隐藏时，下级回复也不会公开展示。' :
      '新笔记通过后才会公开并推送给粉丝。已发布的笔记可以隐藏或恢复。'}</p>
    {notice && <p className="life-success" role="status">{notice}</p>}
    {error ? <p role="alert" className="life-error">{error}</p> : !queue ? <LoadingRows /> :
      !queue.items.length ? <p className="life-empty">暂无匹配内容</p> : <>
        {queue.items.map(row => <article className="review-row" key={row.id}>
          <div><small>#{row.id}　{applicant(kind, row)}　{row.createdAt}</small>
            <strong>{comment ? '笔记 #' + row.blogId + ' · ' : ''}{row.title}</strong>
            <p>{row.content}</p></div>
          <div><small>{labels[kind][row.state]}</small>
            <button className="link" onClick={() => select(row)}>{actions(kind, row.state).length ? '查看与审核' : '查看记录'}</button></div>
        </article>)}
        <footer><button disabled={page === 1} onClick={() => setPage(page - 1)}>上一页</button>
          第 {page} 页<button disabled={!queue.hasMore} onClick={() => setPage(page + 1)}>下一页</button></footer>
      </>}
    {item && queue && <Review key={item.id} items={queue.items} select={select} kind={kind} row={item} close={() => select(undefined)} done={() => {
      select(undefined)
      setNotice('已记录审核结果 · #' + item.id)
      refresh(v => v + 1)
    }} />}
  </>
}

export function Photo({ path, index }: { path: string; index: number }) {
  const [open, toggle] = useState(false)
  const [failed, fail] = useState(false)
  const origin = import.meta.env.VITE_REVIEW_ORIGIN || (import.meta.env.DEV ? 'http://127.0.0.1:5173' : '')
  const src = previewSource(path, origin)
  if (!src) return <small>{path}</small>
  return <div className="review-photo">
    <button type="button" onClick={() => { fail(false); toggle(!open) }}>
      {open ? '收起' : '查看'}图片 {index + 1}
    </button>
    <small>{src.startsWith('https://') ? new URL(src).hostname : '点评站内图片'}</small>
    {open && (failed ? <small>图片暂时无法加载，请核对原图地址。{path}</small> :
      <img src={src} alt={'探店图片 ' + (index + 1)} referrerPolicy="no-referrer" onError={() => fail(true)} />)}
  </div>
}

function Review({ kind, row, items, select, close, done }: {
  kind: Kind; row: Item; items: Item[]; select: (item: Item) => void; close: () => void; done: () => void
}) {
  const modal = useRef<HTMLDialogElement>(null)
  const [history, setHistory] = useState<Log[]>()
  const [failure, report] = useState('')
  const [busy, setBusy] = useState(false)
  const [decision, decide] = useState('')
  const [reason, edit] = useState('')
  const [attempt, retry] = useState(0)
  const path = '/platform/moderation/' + kind + '/' + row.id
  const options = actions(kind, row.state)
  const action = options.find(option => option.title === decision)
  useEffect(() => {
    modal.current?.showModal()
    modal.current?.querySelector('[aria-current]')?.scrollIntoView({ block: 'nearest' })
  }, [])
  useEffect(() => {
    report('')
    const request = new AbortController()
    api<Log[]>({ path: path + '/history', signal: request.signal }).then(setHistory)
      .catch(error => { if (!request.signal.aborted) report(message(error)) })
    return () => request.abort()
  }, [path, attempt])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!action || busy || !history) return
    if (!reason.trim()) return report('请填写审核原因')
    setBusy(true)
    try {
      await api({ path, method: 'PUT', body: { blogId: row.blogId, state: row.state, hide: action.hide, reason: reason.trim() } })
      done()
    } catch (error) {
      report(message(error))
    } finally {
      setBusy(false)
    }
  }

  return <dialog ref={modal} className="editor review-desk" aria-labelledby="review-title"
    onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    {/* 切换对象时重建表单，已有审核意见时禁止误切。 */}
    <div className="review-queue" aria-label="本页审核内容">
      <strong>本页{kind === 'shops' ? '新店申请' : kind === 'blogs' ? '笔记' : '评论'} · {items.length}</strong>
      {(decision || reason) && <small>清空决定和原因后可以切换</small>}
      {items.map(entry => <button key={entry.id} type="button" aria-current={entry.id === row.id ? 'true' : undefined}
        disabled={busy || !!decision || !!reason} onClick={() => select(entry)}>
        <small>#{entry.id} · {labels[kind][entry.state]}</small>
        <strong>{kind === 'comments' ? entry.content : entry.title}</strong>
      </button>)}
    </div>
    <form onSubmit={submit}>
      <div><h2 id="review-title">{row.title}</h2>
        <small>{kind === 'shops' ? '申请 #' + row.id : '笔记 #' + row.blogId}
          {row.shopId && '　商铺 #' + row.shopId}　{applicant(kind, row)}　{labels[kind][row.state]}</small>
        {kind === 'comments' && <small>{row.parentId ? '回复楼层 #' + row.parentId : '一级评论'}{row.blogHidden ? ' · 所属笔记已隐藏' : ''}</small>}
        {kind === 'shops' && row.merchantPhone && <p>联系电话　{row.merchantPhone}</p>}
        <p className="review-text">{row.content}</p>
        {/* 用户提交的外链不自动加载，避免在审核页向第三方传递访问数据。 */}
        {kind === 'shops' && !row.images && <small>暂未上传照片</small>}
        {row.images && row.images.split(',').map((path, i) => <Photo key={i} path={path} index={i} />)}
      </div>
      <details><summary>最近审核记录（{history?.length ?? '…'}）</summary>
        {history?.map((log, i) => <p key={i}><small>{log.createdAt}　审核人 #{log.reviewerId}</small>
          {labels[kind][log.oldStatus]} → {labels[kind][log.newStatus]}　{log.reason}</p>)}
      </details>
      {!!options.length && <>
        <label>审核决定<select required disabled={busy} value={decision} onChange={event => decide(event.target.value)}>
          <option value="">请选择</option>
          {options.map(option => <option key={option.title}>{option.title}</option>)}
        </select></label>
        <label>审核原因<textarea required name="reason" value={reason} onChange={event => edit(event.target.value)} maxLength={300} rows={3} disabled={busy} /></label>
      </>}
      {failure && <div className="life-error" role="alert">{failure}
        {!history && <button type="button" onClick={() => retry(attempt + 1)}>重新读取记录</button>}
      </div>}
      <div className="actions"><button type="button" onClick={close} disabled={busy}>取消</button>
        {!!options.length && <button disabled={busy || !action || !history} className={action?.hide ? 'stop' : 'primary'}>
          {busy ? '正在提交…' : '确认' + (decision || '审核')}</button>}</div>
    </form>
  </dialog>
}
