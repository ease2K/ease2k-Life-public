import { useCallback, useEffect, useRef, useState } from 'react'
import { refundStates } from '@life/shared-types'
import { appealRefund, applyRefund, errorMessage, getRefund } from '../api/customer'

// 只以服务端最新进度决定是否显示申请和申诉入口。
export default function RefundPanel({ id }: { id: number }) {
  const [data, setData] = useState<Awaited<ReturnType<typeof getRefund>>>()
  const [editing, setEditing] = useState(false)
  const [amount, setAmount] = useState('')
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const saving = useRef(false)
  const sequence = useRef(0)

  const load = useCallback(async () => {
    if (saving.current) return
    const version = ++sequence.current
    setBusy(true)
    setError('')
    try {
      const row = await getRefund(id)
      if (sequence.current === version) {
        setData(row)
        if (row.state && row.state !== 'REJECTED') setEditing(false)
      }
    } catch (e) {
      if (sequence.current === version) setError(errorMessage(e))
    } finally {
      if (sequence.current === version) setBusy(false)
    }
  }, [id])
  useEffect(() => {
    void load()
    return () => { sequence.current++ }
  }, [load])

  const appeal = data?.state === 'REJECTED'
  const canSubmit = reason.trim() && (appeal || (/^[0-9]{1,10}([.][0-9]{1,2})?$/.test(amount) &&
    Number(amount) > 0 && Number(amount) <= Number(data?.paid)))
  async function submit() {
    if (busy || saving.current || !canSubmit) return
    saving.current = true
    setBusy(true)
    try {
      if (appeal) await appealRefund(id, reason.trim())
      else await applyRefund(id, amount, reason.trim())
      setEditing(false)
      setReason('')
    } catch (e) {
      // 网络中断后要求先查询结果，防止将已受理的请求当成失败。
      setError(errorMessage(e))
      setBusy(false)
      return
    } finally {
      saving.current = false
    }
    await load()
  }

  return <div className="order-panel aftercare-panel">
    <div className="aftercare-row">
      <span className="ui-h2">售后退款</span>
      <button className="refund-refresh control" disabled={busy} onClick={() => void load()}>{busy ? '处理中…' : '刷新进度'}</button>
    </div>
    {error ? <div className="life-error" role="alert">{error}</div> : data && <>
      {data.state && <>
        <div className="ui-strong">{refundStates[data.state]} · ¥{Number(data.amount).toFixed(2)}</div>
        <div className="order-note">{data.createdAt} · {data.reason}</div>
        {data.merchantNote && <div className="order-note">商家 · {data.merchantAt} · {data.merchantNote}</div>}
        {data.appeal && <div className="order-note">申诉 · {data.appealedAt} · {data.appeal}</div>}
        {data.platformNote && <div className="order-note">平台 · {data.platformAt} · {data.platformNote}</div>}
      </>}
      {(!data.state || appeal) && (!editing ?
        <button className="quiet control" disabled={busy} onClick={() => {
          setAmount(Number(data.paid).toFixed(2))
          setReason('')
          setEditing(true)
        }}>{appeal ? '申请平台介入' : '申请退款'}</button>
        : <div className="order-field">
          {!appeal && <>
            <span className="ui-strong">退款金额（元）</span>
            <input inputMode="decimal" className="order-input" aria-label="退款金额" value={amount} disabled={busy} onChange={event => setAmount(event.currentTarget.value)} />
            <span className="order-note">最多 ¥{Number(data.paid).toFixed(2)}，可改为部分金额。每单只能申请一次，模拟退款不退券。</span>
          </>}
          <textarea
            className="order-input order-remark"
            aria-label={appeal ? '补充申诉理由' : '填写退款原因'}
            placeholder={appeal ? '补充申诉理由' : '填写退款原因'}
            maxLength={300}
            disabled={busy}
            value={reason}
            onChange={event => setReason(event.currentTarget.value)}
          />
          <div className="refund-actions">
            <button className="quiet control" disabled={busy} onClick={() => setEditing(false)}>取消</button>
            <button className="primary control" disabled={busy || !canSubmit} onClick={() => void submit()}>
              {appeal ? '提交申诉' : '提交退款申请'}
            </button>
          </div>
        </div>)}
    </>}
  </div>
}
