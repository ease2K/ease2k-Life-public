import assert from 'node:assert/strict'
import test from 'node:test'
import { createCommentDrafts } from './src/utils/commentDrafts.ts'

// 模拟切换排序后重建输入框与慢请求重叠，旧响应只处理自己的目标。
test('等待发送时不能重复提交，失败保留原文，成功只清除对应回复', () => {
  const drafts = createCommentDrafts()
  drafts.edit(0, '顶层')
  drafts.edit(21, ' 甲 ')
  drafts.edit(22, '乙')
  assert.equal(drafts.begin(21), '甲')
  drafts.edit(21, '覆盖')
  assert.equal(drafts.begin(21), undefined)
  drafts.finish(21, false)
  assert.deepEqual(drafts.store.getState().get(21), { content: ' 甲 ', pending: false })
  assert.equal(drafts.begin(21), '甲')
  drafts.finish(21, true)
  assert.equal(drafts.store.getState().has(21), false)
  assert.equal(drafts.begin(0), '顶层')
  assert.equal(drafts.begin(22), '乙')
})

test('新页面不继承草稿，空白禁止提交，主动清空移除记录', () => {
  const drafts = createCommentDrafts()
  drafts.edit(1, '备注')
  assert.equal(createCommentDrafts().begin(1), undefined)
  drafts.edit(1, ' ')
  assert.equal(drafts.begin(1), undefined)
  drafts.edit(1, '')
  assert.equal(drafts.store.getState().size, 0)
})
