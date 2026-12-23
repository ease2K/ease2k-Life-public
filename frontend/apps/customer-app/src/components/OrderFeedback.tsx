import { Button, Text, Textarea, View } from '@tarojs/components'
import { useDidShow } from '@tarojs/taro'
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
  useDidShow(() => { void load() })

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

  return <View className="order-panel">
    <View className="ui-h2">订单评价</View>
    {loading ? <View className="order-note">正在读取评价…</View>
      : error ? <View className="life-error" role="alert"><Text>{error}</Text>
        <Button className="quiet control" onClick={() => void load()}>重新查询</Button></View>
      : review ? <>
        <View className="row-container"><Text className="ui-strong">{'★'.repeat(review.rating)} · 已购</Text>
          <Text className="order-note">{review.createdAt}</Text></View>
        <View className="ui-p" style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{review.content}</View>
        {review.reply && <View className="order-field">
          <Text className="ui-strong">商家回复 · {review.repliedAt}</Text>
          <View className="ui-p" style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{review.reply}</View>
        </View>}
      </> : <>
        <View className="row-container">
          <View style={{ display: 'flex' }}>
            {[1, 2, 3, 4, 5].map(star => <Button key={star} className="quiet control"
              aria-label={star + ' 星'} disabled={saving} onClick={() => setRating(star)}
              style={{ padding: '0 6px', minWidth: 0, fontSize: '24px' }}>{star <= rating ? '★' : '☆'}</Button>)}
          </View>
          <Text className="order-note">{labels[rating]}</Text>
        </View>
        <View className="order-field">
          <Textarea value={content} disabled={saving} maxlength={300} placeholder="说说口味、包装或配送体验"
            onInput={event => setContent(event.detail.value)} />
        </View>
        <View className="order-note">评价将匿名公开，每单限评一次。请勿填写联系方式或地址。{content.length}/300</View>
        <Button className="primary control" disabled={saving || !rating || !content.trim()} onClick={publish}>
          {saving ? '正在发布…' : '发布评价'}
        </Button>
      </>}
  </View>
}
