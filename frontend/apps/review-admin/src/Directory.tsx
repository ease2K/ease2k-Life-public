import { DataTable, ShopFilters, LoadingRows, useViewState } from '@life/admin-ui'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { RefreshCw } from 'lucide-react'
import { Pagination } from '../../merchant-web/src/components/common/ui'
import { InitialPasswordDialog } from '../../merchant-web/src/pages/employee/EmployeesPage'
import {
  api, canApprove, decisionRequest, listPath, message, pageSize, serviceRequest, services, states,
  type Application, type Filters, type Page, type Shop,
} from './platform'
import Owners from './Owners'
import { ProfileEditor } from './Catalog'

type Row = Shop | Application
const actions = { NEW: '开通外卖', ENABLED: '停用服务', DISABLED: '恢复服务' }
const business = { OPEN: '营业中', CLOSED: '打烊', UNKNOWN: '暂不可用' }

export default function Directory({ resource }: { resource: 'shops' | 'applications' }) {
  const shops = resource === 'shops'
  const [filters, setFilters] = useViewState<Filters>(resource + ":filters", shops ? { service: 'ALL' } : { state: 'PENDING' })
  const [page, setPage] = useViewState(resource + ':page', 1)
  const [size, setSize] = useViewState(resource + ':size', pageSize)
  const [version, setVersion] = useState(0)
  const [data, setData] = useState<Page<Row>>()
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [ownerShop, manageOwners] = useState<Shop>()
  const [editing, edit] = useState<Shop>()
  const [selected, select] = useState<Row>()
  const path = listPath(resource, page, filters, size)

  useEffect(() => {
    const controller = new AbortController()
    setData(undefined)
    setError('')
    api<Page<Row>>({ path, signal: controller.signal }).then(result => {
      if (controller.signal.aborted) return
      // 审核或停用后，当前筛选的末页可能已没有记录。
      const end = Math.max(1, Math.ceil(result.total / size))
      if (page > end) setPage(end)
      else setData(result)
    }).catch(failure => {
      if (!controller.signal.aborted) setError(message(failure))
    })
    return () => controller.abort()
  }, [path, page, size, version])

  function refresh(text = '') {
    setNotice(text)
    setVersion(value => value + 1)
  }
  function filter(next: Filters) {
    setFilters(next)
    setPage(1)
    refresh()
  }

  return <>
    {!shops && <p className="policy">此处只审核已公开店铺的外卖服务。新店资料请前往「新店审核」。</p>}
    {shops ? <ShopFilters key={JSON.stringify(filters)} values={filters} services={services}
      apply={filter} reset={() => filter({ service: 'ALL' })} /> : <div className="tabs">
      {Object.entries({ ...states, ALL: '全部申请' }).map(([state, label]) =>
        <button key={state} aria-pressed={filters.state === state} onClick={() => filter({ state })}>{label}</button>)}
    </div>}
    <div className="summary">
      <strong>{data ? '共 ' + data.total + (shops ? ' 家商铺' : ' 份申请') : '查询结果'}</strong>
      <button onClick={() => refresh()}><RefreshCw size={15} />刷新</button>
    </div>
    {notice && <p role="status" className="life-success">{notice}</p>}
    {error ? <p role="alert" className="life-error">{error}</p> :
      !data ? <LoadingRows /> :
      !data.records.length ? <p className="life-empty">{shops ? '没有匹配的商铺，请调整筛选条件' : '暂无符合条件的外卖申请'}</p> :
      <><DataTable headers={shops ? ['商铺 / 编号', '城市与地址', '外卖服务', '营业状态', '操作'] : ['商铺 / 申请编号', '联系人', '申请时间', '状态', '处理记录']}>
        {data.records.map(row => 'service' in row ? <tr key={row.id}>
          <td><strong>{row.name}</strong><small>#{row.id}</small></td>
          <td>{row.city}<small>{row.address}</small></td>
          <td><span className={row.service}>{services[row.service]}</span></td>
          <td>{row.business ? business[row.business] : '—'}</td>
          <td><div className="inline-actions">
            <button className="link" onClick={() => edit(row)}>编辑资料</button>
            {row.service !== 'NEW' && <button className="link" onClick={() => manageOwners(row)}>店长账号</button>}
            <button className={row.service === 'ENABLED' ? 'danger' : 'link'} onClick={() => select(row)}>{actions[row.service]}</button></div></td>
        </tr> : <tr key={row.id}>
          <td><strong>{row.shopName} · #{row.shopId}</strong><small>申请 #{row.id} · {row.address}</small>
            {row.merchantUsername && <small>{canApprove(row) ? '商家申请' : '非店主申请'} · {row.merchantUsername}</small>}</td>
          <td>{row.contact}<small>尾号 {row.phone.slice(-4)}</small></td>
          <td>{row.createdAt.replace('T', ' ')}</td><td><span className={row.state}>{states[row.state]}</span></td>
          <td>{row.state === 'PENDING' ? <button className="link" onClick={() => select(row)}>审核</button> : <>
            {row.username && <p>店长账号 {row.username}</p>}{row.note || '—'}
            {row.reviewerId && <small>审核人 #{row.reviewerId} · {row.reviewedAt?.replace('T', ' ')}</small>}
          </>}</td>
        </tr>)}
      </DataTable>
      <div className="platform-business">
        <Pagination page={page} pageSize={size} total={data.total} setPage={setPage}
          setPageSize={value => { setSize(value); setPage(1) }} />
      </div></>}
    {ownerShop && <div className="platform-business"><Owners shop={ownerShop} close={() => manageOwners(undefined)} /></div>}
    {editing && <ProfileEditor id={editing.id} close={() => edit(undefined)}
      done={() => { edit(undefined); refresh('商铺资料已更新') }} />}
    {selected && <Operation row={selected} close={() => select(undefined)} refresh={refresh} />}
  </>
}

function Operation({ row, close, refresh }: { row: Row; close: () => void; refresh: (text: string) => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  const [decision, setDecision] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [credential, setCredential] = useState<{ username: string; password: string }>()
  const shop = 'service' in row
  const activate = shop ? row.service === 'NEW' : decision === 'APPROVE'
  const createOwner = activate && !row.merchantUsername
  const stop = shop && row.service === 'ENABLED'
  useEffect(() => { ref.current?.showModal() }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    const values = new FormData(event.currentTarget)
    const username = String(values.get('username') ?? '').trim()
    setBusy(true)
    setError('')
    try {
      const request = shop ? serviceRequest(row, username) :
        decisionRequest(row.id, activate, String(values.get('note')), username, row)
      const result = await api<{ initialPassword?: string } | null>(request)
      // 初始密码只保留在当前弹窗，关闭后不写入列表或会话。
      if (createOwner && result?.initialPassword) setCredential({ username, password: result.initialPassword })
      else close()
      refresh(createOwner && !result?.initialPassword ? '已开通，请在商铺管理的「店长账号」中重置初始密码。' :
        activate && row.merchantUsername ? '已开通外卖，商家可使用原账号管理。' :
        activate ? '已开通外卖服务' : shop ? '已更新外卖服务状态' : '已驳回外卖申请')
    } catch (failure) {
      setError(message(failure))
    } finally {
      setBusy(false)
    }
  }

  if (credential) return <div className="platform-business">
    <InitialPasswordDialog title="外卖已开通，请向核实后的店长交付账号" username={credential.username}
      initialPassword={credential.password} onClose={close} />
  </div>
  return <dialog ref={ref} aria-labelledby="title" onCancel={event => { event.preventDefault(); if (!busy) close() }}>
    <form onSubmit={submit}>
      <h2 id="title">{shop ? actions[row.service] : '外卖开通审核'}</h2>
      <div><strong>{shop ? row.name : row.shopName} · #{shop ? row.id : row.shopId}</strong><small>{row.address}</small></div>
      {!shop && <>
        <div>{row.contact} · {row.phone}<p>{row.statement}</p></div>
        {!canApprove(row) && <p className="life-error">此申请并非店主提交，只能驳回。请通知商家使用注册账号申请。</p>}
        <label>审核结果<select required disabled={busy} value={decision} onChange={event => setDecision(event.target.value)}>
          <option value="">请选择</option>{canApprove(row) && <option value="APPROVE">通过并开通外卖</option>}<option value="REJECT">驳回</option>
        </select></label>
        <label>审核意见（申请人可见）<textarea name="note" rows={3} required disabled={busy} maxLength={300} /></label>
      </>}
      {activate && <>
        {row.merchantUsername
          ? <p>开通后由商家账号 <strong>{row.merchantUsername}</strong> 管理外卖，沿用原密码。新店默认打烊。</p>
          : <label>店长账号<input name="username" autoComplete="off" required disabled={busy} pattern="[A-Za-z][A-Za-z0-9_]{3,19}" />
          <small>字母开头，4 至 20 位字母、数字或下划线。新店默认打烊。</small></label>}
        <label className="check"><input type="checkbox" required disabled={busy} />已核实经营权{createOwner && '和账号接收人'}</label>
      </>}
      {shop && !activate && <p>{stop ? '顾客点餐入口和外卖管理功能将暂停，历史数据保留。有未完成订单时无法停用。' :
        '恢复后沿用原账号、库存和营业开关。'}</p>}
      {error && <p role="alert" className="life-error">{error}</p>}
      <div className="actions"><button type="button" disabled={busy} onClick={close}>取消</button>
        <button className={stop ? 'stop' : 'primary'} disabled={busy || (!shop && !decision)}>
          {busy ? '提交中…' : activate ? '确认开通' : stop ? '确认停用' : shop ? '确认恢复' : '提交审核结果'}
        </button></div>
    </form>
  </dialog>
}
