import type { Refund } from '@life/shared-types'

export interface RefundStep {
  title: string
  at?: string
  note?: string
  waiting?: boolean
}

// 接口时间精确到分钟，同一分钟内的多次操作也要按售后流程排列。
export function refundTimeline(refund: Refund): RefundStep[] {
  const steps: RefundStep[] = [
    { title: '已提交退款申请', at: refund.createdAt, note: refund.reason },
  ]
  if (refund.state === 'PENDING') {
    steps.push({ title: '等待商家审核', waiting: true })
    return steps
  }

  // 商家同意和平台改判共用 REFUNDED。申诉或裁决记录可区分两条路径。
  const escalated = refund.state === 'APPEALED' || refund.state === 'CLOSED'
    || !!(refund.appealedAt || refund.appeal || refund.platformAt || refund.platformNote)
  if (refund.state === 'REFUNDED' && !escalated) {
    steps.push({ title: '商家同意退款', at: refund.merchantAt, note: refund.merchantNote })
    return steps
  }
  if (refund.state !== 'REJECTED' && !escalated) return steps

  steps.push({ title: '商家拒绝退款', at: refund.merchantAt, note: refund.merchantNote })
  if (refund.state === 'REJECTED') return steps

  steps.push({ title: '已提交平台申诉', at: refund.appealedAt, note: refund.appeal })
  if (refund.state === 'APPEALED') {
    steps.push({ title: '等待平台裁决', waiting: true })
  } else if (refund.state === 'CLOSED' || refund.state === 'REFUNDED') {
    steps.push({
      title: refund.state === 'CLOSED' ? '平台驳回申诉' : '平台同意退款',
      at: refund.platformAt,
      note: refund.platformNote,
    })
  }
  return steps
}
