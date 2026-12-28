import assert from 'node:assert/strict'
import test from 'node:test'
import { refundTimeline } from '../apps/takeout-app/src/components/refund-timeline.ts'

const at = '2026-12-28 15:00'
const application = { paid: '35.00', amount: '12.50', createdAt: at, reason: '少送一份' }
const rejected = { ...application, merchantAt: at, merchantNote: '商家说明' }
const appeal = { ...rejected, appealedAt: at, appeal: '补充说明' }

// 尚未处理的阶段没有时间，也不提前显示申诉或退款结果。
test('申请待审、商家拒绝和直接同意分别展示真实阶段', () => {
  const pending = refundTimeline({ ...application, state: 'PENDING' })
  assert.deepEqual(pending, [
    { title: '已提交退款申请', at, note: application.reason },
    { title: '等待商家审核', waiting: true },
  ])
  const denied = refundTimeline({ ...rejected, state: 'REJECTED' })
  assert.equal(denied.length, 2)
  assert.deepEqual(denied[1], { title: '商家拒绝退款', at, note: rejected.merchantNote })
  const approved = refundTimeline({ ...application, state: 'REFUNDED', merchantAt: at, merchantNote: '同意' })
  assert.equal(approved.length, 2)
  assert.deepEqual(approved[1], { title: '商家同意退款', at, note: '同意' })
})

// 同一分钟申请、拒绝、申诉、裁决，仍按流程保留各自的说明。
test('申诉待审及平台两种裁决保留商家原结论', () => {
  const waiting = refundTimeline({ ...appeal, state: 'APPEALED' })
  assert.deepEqual(waiting.map(step => step.title), ['已提交退款申请', '商家拒绝退款', '已提交平台申诉', '等待平台裁决'])
  assert.deepEqual(waiting.at(-1), { title: '等待平台裁决', waiting: true })
  for (const [state, title] of [['REFUNDED', '平台同意退款'], ['CLOSED', '平台驳回申诉']]) {
    const steps = refundTimeline({ ...appeal, state, platformAt: at, platformNote: '核实结果' })
    assert.deepEqual(steps.slice(0, 3), waiting.slice(0, 3))
    assert.deepEqual(steps.map(step => step.note), ['少送一份', '商家说明', '补充说明', '核实结果'])
    assert.deepEqual(steps.at(-1), { title, at, note: '核实结果' })
  }
})

// 缺少可选的说明或时间时，不能用其他节点的时间补齐，也不能误判为商家直接退款。
test('仅保留平台裁决时间的退款仍识别为申诉路径', () => {
  const steps = refundTimeline({ ...application, state: 'REFUNDED', platformAt: at })
  assert.equal(steps.at(-1).title, '平台同意退款')
  assert.equal(steps[1].at, undefined)
  assert.equal(steps[2].note, undefined)
})
