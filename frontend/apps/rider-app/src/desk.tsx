import { Bike, MapPin, Phone, RefreshCw, Store, Timer } from 'lucide-react'
import { useCallback, useEffect, useRef, useState } from 'react'
import { AccessDenied, actions, api, fetchDesk, mine, remaining, taskPath, type Action, type Desk, type Session, type Task } from './dispatch'

type Snapshot = Desk & { received: number }
const labels = { ACCEPT: '接单', REJECT: '拒单', PICKUP: '确认取餐', DELIVER: '确认送达' }

export function RiderDesk({ session, logout }: { session: Session; logout: (message: string) => void }) {
  const [desk, setDesk] = useState<Snapshot>()
  const [shop, setShop] = useState('')
  const [loading, setLoading] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [confirming, setConfirming] = useState<{ task: Task; action: Action }>()
  const dialogRef = useRef<HTMLDialogElement>(null)
  const pending = useRef<AbortController | undefined>(undefined)
  const writing = useRef(false)
  const token = session.token

  // 后台轮询只读本人任务。派单变化、退出或新操作开始后，迟到响应一律丢弃。
  const refresh = useCallback(async () => {
    if (writing.current || document.hidden) return
    pending.current?.abort()
    const request = new AbortController()
    pending.current = request
    setLoading(true)
    try {
      const next = await fetchDesk(token, request.signal)
      if (request.signal.aborted) return
      if (!document.hidden) setDesk({ ...next, received: Date.now() })
      setError('')
    } catch (e) {
      if (request.signal.aborted) return
      if (e instanceof AccessDenied) return logout(e.message)
      // 未能确认归属时收起旧地址，避免误送已转派的任务。
      setDesk(undefined)
      setError(e instanceof Error ? e.message : '读取失败，请刷新。')
    } finally {
      if (!request.signal.aborted) {
        pending.current = undefined
        setLoading(false)
      }
    }
  }, [token, logout])

  useEffect(() => {
    const controller = new AbortController()
    void api<{ name: string }>('/merchant/current', token, 'GET', undefined, controller.signal)
      .then(current => { if (!controller.signal.aborted) setShop(current.name) })
      .catch(e => { if (!controller.signal.aborted && e instanceof AccessDenied) logout(e.message) })
    // 切到后台立即收起顾客资料，恢复时重新核验。正在提交的任务不因切后台而取消。
    const resume = () => {
      if (!document.hidden) return void refresh()
      if (!writing.current) pending.current?.abort()
      setDesk(undefined)
    }
    const timer = window.setInterval(() => { if (!pending.current) resume() }, 10000)
    resume()
    document.addEventListener('visibilitychange', resume)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', resume)
      controller.abort()
      pending.current?.abort()
    }
  }, [refresh, token, logout])

  async function write(path: string, success: string) {
    if (writing.current) return
    writing.current = true
    setBusy(true)
    setNotice('')
    pending.current?.abort()
    const request = new AbortController()
    pending.current = request
    let denied = false
    try {
      await api(path, token, 'PUT', undefined, request.signal)
      if (!request.signal.aborted) setNotice(success)
    } catch (e) {
      if (request.signal.aborted) return
      if (e instanceof AccessDenied) {
        denied = true
        return logout(e.message)
      }
      setNotice(e instanceof Error ? e.message : '操作未确认，请核对最新进度。')
    } finally {
      // 无论结果如何都释放 pending 与写锁，避免后台结束写操作时阻塞后续 10s 轮询。
      if (pending.current === request) pending.current = undefined
      writing.current = false
      if (!request.signal.aborted) {
        setBusy(false)
        setDesk(undefined)
        // 401 已登出或页面在后台时不立即发刷新请求，回到前台后由 visibilitychange 接管。
        if (!denied && !document.hidden) void refresh()
      }
    }
  }

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return
    if (confirming && !dialog.open) dialog.showModal()
    else if (!confirming && dialog.open) dialog.close()
  }, [confirming])

  function runAction(task: Task, action: Action) {
    if (desk && task.state === 'OFFERED' && remaining(task.seconds, desk.received, Date.now()) === 0) {
      setNotice('接单时间已到，正在重新核对派单。')
      return void refresh()
    }
    void write(taskPath(task, action), '订单 ' + task.number + ' 已' + labels[action].replace('确认', '') + '。')
  }

  function act(task: Task, action: Action) {
    // 拒单、取餐、送达均不可逆，改用应用内弹窗二次确认，避免移动端容器拦截原生 confirm。
    if (action !== 'ACCEPT') {
      setConfirming({ task, action })
      return
    }
    runAction(task, action)
  }

  const profile = desk?.profile
  return <>
    <section className="identity">
      <div><h1>{session.name}</h1><p><Store size={16} />{shop || '本店配送'}</p></div>
      {profile && <button className={profile.online ? 'secondary' : 'primary'}
        disabled={busy || !!desk?.tasks.length}
        onClick={() => void write(mine + '?online=' + !profile.online, profile.online ? '已停止接收新任务。' : '已上线，等待本店派单。')}>
        {profile.online ? '下线' : '上线接单'}
      </button>}
    </section>
    {desk && <p className="capacity">
      <b className={desk.profile.online ? 'online' : ''}>{desk.profile.online ? '在线' : '离线'}</b>
      <span>{desk.profile.district ? '区县 ' + desk.profile.district : '不限区县'}</span>
      <span>任务 {desk.tasks.length} / {desk.profile.capacity}</span>
    </p>}
    <div className="heading">
      <h2>我的配送</h2>
      <button className="text" disabled={loading || busy} onClick={refresh}><RefreshCw size={17} />{loading ? '刷新中…' : '刷新'}</button>
    </div>
    {notice && <p className="notice" role="status">{notice}</p>}
    {error && <p className="life-error" role="alert">{error}</p>}
    {desk && (desk.tasks.length ? <>
      {(['OFFERED', 'ACCEPTED', 'PICKED'] as const).map(state =>
        desk.tasks.filter(task => task.state === state).map(task =>
          <Ticket key={task.id} task={task} received={desk.received} busy={busy} act={act} />))}
      <p className="hint">完成所有任务后才能下线。退出登录不会停止派单。</p>
    </> : <section className="empty">
      <Bike size={46} strokeWidth={1.5} />
      <h2>{desk.profile.online ? '等待本店派单' : '当前已下线'}</h2>
      <p>{desk.profile.online ? '页面可见时每 10 秒刷新，结束配送请先下线。' : '上线后可接收店长分配的配送任务。'}</p>
    </section>)}
    <dialog
      ref={dialogRef}
      className="confirm-dialog"
      onCancel={event => {
        event.preventDefault()
        if (!busy) setConfirming(undefined)
      }}
    >
      {confirming && <>
        <h3>{labels[confirming.action]}</h3>
        <p>订单 {confirming.task.number}，确定{labels[confirming.action]}？</p>
        <div className="actions">
          <button className="secondary" disabled={busy} onClick={() => setConfirming(undefined)}>取消</button>
          <button
            className="primary"
            disabled={busy}
            onClick={() => {
              const target = confirming
              setConfirming(undefined)
              runAction(target.task, target.action)
            }}
          >
            {labels[confirming.action]}
          </button>
        </div>
      </>}
    </dialog>
  </>
}

function Ticket({ task, received, busy, act }: {
  task: Task; received: number; busy: boolean; act: (task: Task, action: Action) => void
}) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (task.state !== 'OFFERED') return
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [task.state])
  const seconds = task.state === 'OFFERED' ? remaining(task.seconds, received, now) : null
  const { label, action } = actions[task.state]
  return <article>
    <div className="heading">
      <strong>{label}</strong>
      {seconds !== null && <span className="time"><Timer size={17} />{seconds > 0 ? seconds + ' 秒' : '已超时'}</span>}
    </div>
    <p className="number">订单号 {task.number}</p>
    {task.state === 'OFFERED' ? <p>配送区县 {task.district || '未指定'}，接单后显示收货地址。</p> : <>
      <h3><MapPin size={20} />{task.address || '请联系店长核实地址'}</h3>
      <p className="contact">{task.consignee}
        {task.phone && <a href={'tel:' + task.phone}><Phone size={17} />{task.phone}</a>}
      </p>
    </>}
    <div className="actions">
      {task.state === 'OFFERED' && <button disabled={busy || seconds === 0} className="secondary" onClick={() => act(task, 'REJECT')}>拒单</button>}
      <button className="primary" disabled={busy || seconds === 0} onClick={() => act(task, action)}>{labels[action]}</button>
    </div>
  </article>
}
