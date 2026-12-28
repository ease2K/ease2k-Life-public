import { useCallback, useEffect, useRef, useState } from 'react'
import { refundStates, type Refund } from '@life/shared-types'
import { refundTimeline } from './refund-timeline'
import { appealRefund, applyRefund, errorMessage, getRefund } from '../api/customer'
import '../styles/refund-timeline.css'

// 退款成功时标明模拟退款，时间线只显示实际经历的阶段和当前等待事项。
function RefundProgress({ refund }: { refund: Refund }) {
  const steps = refundTimeline(refund)
  return <>
    <div className="aftercare-row ui-strong" role="status">
      <span>{refundStates[refund.state] ?? '退款进度待确认'}</span>
      <span>{refund.state !== 'REFUNDED' && '申请金额 '}¥{Number(refund.amount).toFixed(2)}</span>
    </div>
    <ol className="refund-timeline" aria-label="退款进度">
      {steps.map((step, index) => (
        <li key={step.title} className={step.waiting ? 'waiting' : undefined}
          aria-current={index === steps.length - 1 ? 'step' : undefined}>
          <div className="aftercare-row">
            <strong>{step.title}</strong>
            {step.at && <time dateTime={step.at.replace(' ', 'T')}>{step.at}</time>}
          </div>
          {step.note && <div className="order-note">{step.note}</div>}
        </li>
      ))}
    </ol>
  </>
}

// 只以服务端最新进度决定是否显示申请和申诉入口。
export default function RefundPanel({ id }: { id: number }) {
  const [data, setData] = useState<Awaited<ReturnType<typeof getRefund>>>()
  const [editing, setEditing] = useState<'apply' | 'appeal'>()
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
        // 其他设备已提交申请时，不能把正在编辑的退款原因当成平台申诉草稿。
        const stage = !row.state ? 'apply' : row.state === 'REJECTED' ? 'appeal' : undefined
        setEditing(current => current === stage ? current : undefined)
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
      setEditing(undefined)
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
    {error && <div className="life-error" role="alert">
      {error}{data?.state && ' 以下为上次查询的进度，请刷新后再操作。'}
    </div>}
    {data?.state && <RefundProgress refund={data} />}
    {!error && data && (!data.state || appeal) && (!editing ?
        <button className="quiet control" disabled={busy} onClick={() => {
          setAmount(Number(data.paid).toFixed(2))
          setReason('')
          setEditing(appeal ? 'appeal' : 'apply')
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
            <button className="quiet control" disabled={busy} onClick={() => setEditing(undefined)}>取消</button>
            <button className="primary control" disabled={busy || !canSubmit} onClick={() => void submit()}>
              {appeal ? '提交申诉' : '提交退款申请'}
            </button>
          </div>
        </div>)}
  </div>
}
