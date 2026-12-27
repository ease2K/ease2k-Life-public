import { useCallback, useEffect, useRef, useState } from 'react'
import type { OrderReview } from '@life/shared-types'
import { errorMessage, getOrderReview, publishOrderReview } from '../api/customer'

const labels = ['请选择星级', '很不满意', '不满意', '一般', '满意', '非常满意']

// 评价独立加载，失败不影响查看订单及再来一单。
export default function OrderFeedback({ id }: { id: number }) {
  const [review, setReview] = useState<OrderReview>()
  const [rating, setRating] = useState(0)
  const [content, setContent] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const sequence = useRef(0)
  const pending = useRef(false)

  const load = useCallback(async () => {
    if (pending.current) return
    const request = ++sequence.current
    setLoading(true)
    setError('')
    try {
      const data = await getOrderReview(id)
      if (request === sequence.current) setReview(data.review)
    } catch (reason) {
      if (request === sequence.current) setError(errorMessage(reason))
    } finally {
      if (request === sequence.current) setLoading(false)
    }
  }, [id])
  useEffect(() => {
    void load()
    return () => { sequence.current++ }
  }, [load])

  async function publish() {
    if (pending.current || !rating || !content.trim()) return
    pending.current = true
    setSaving(true)
    try {
      setReview(await publishOrderReview(id, rating, content.trim()))
    } catch (reason) {
      // 网络中断时先查结果，保留草稿以便确认未发布后重试。
      setError(errorMessage(reason))
    } finally {
      pending.current = false
      setSaving(false)
    }
  }

  return <div className="order-panel aftercare-panel">
    <div className="ui-h2">订单评价</div>
    {loading ? <div className="order-note">正在读取评价…</div>
      : error ? <div className="life-error aftercare-row" role="alert"><span>{error}</span>
        <button className="quiet control" onClick={() => void load()}>重新查询</button></div>
      : review ? <>
        <div className="aftercare-row"><span className="ui-strong">{'★'.repeat(review.rating)} · 已购</span>
          <span className="order-note">{review.createdAt}</span></div>
        <div className="ui-p" style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{review.content}</div>
        {review.reply && <div className="order-field">
          <span className="ui-strong">商家回复 · {review.repliedAt}</span>
          <div className="ui-p" style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{review.reply}</div>
        </div>}
      </> : <>
        <div className="aftercare-row">
          <div className="rating-stars" role="group" aria-label="订单星级">
            {[1, 2, 3, 4, 5].map(star => <button key={star} className="control" aria-pressed={star === rating}
              aria-label={star + ' 星'} disabled={saving} onClick={() => setRating(star)}
              data-filled={star <= rating}>{star <= rating ? '★' : '☆'}</button>)}
          </div>
          <span className="order-note">{labels[rating]}</span>
        </div>
        <div className="order-field">
          <textarea
            className="order-input order-remark"
            aria-label="订单评价内容"
            placeholder="说说口味、包装或配送体验"
            maxLength={300}
            disabled={saving}
            value={content}
            onChange={event => setContent(event.currentTarget.value)}
          />
        </div>
        <div className="order-note">评价将匿名公开，每单限评一次。请勿填写联系方式或地址。{content.length}/300</div>
        <button className="primary control" disabled={saving || !rating || !content.trim()} onClick={publish}>
          {saving ? '正在发布…' : '发布评价'}
        </button>
      </>}
  </div>
}
