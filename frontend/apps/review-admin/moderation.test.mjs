import test from 'node:test'
import assert from 'node:assert/strict'
import { actions, applicant, previewSource, queuePath } from './src/moderation-data.ts'

test('相同状态值在笔记和评论中对应不同审核操作，删除不可恢复', () => {
  assert.deepEqual(actions('blogs', 2).map(item => item.title), ['通过', '驳回'])
  assert.deepEqual(actions('blogs', 3), [])
  assert.deepEqual(actions('blogs', 1), [{ hide: false, title: '恢复' }])
  assert.deepEqual(actions('comments', 1).map(item => item.title), ['通过', '隐藏'])
  assert.deepEqual(actions('comments', 3), [])
  assert.deepEqual(actions('comments', 2), [{ hide: false, title: '恢复' }])
})

test('新店申请通过或驳回后只读', () => {
  assert.deepEqual(actions('shops', 2).map(item => item.title), ['通过', '驳回'])
  for (const state of [0, 1, 3]) assert.deepEqual(actions('shops', state), [])
})

test('审核搜索词不会覆盖状态或页码', () => {
  assert.equal(queuePath('comments', '2', ' a&page=1 ', 3), '/platform/moderation/comments?state=2&keyword=a%26page%3D1&page=3')
})

test('审核预览只映射已知站内图片或 HTTPS 地址', () => {
  assert.equal(previewSource('/blogs/1/2/a.jpg', 'https://example.com'), 'https://example.com/imgs/blogs/1/2/a.jpg')
  assert.equal(previewSource('/wuhan.svg', ''), '/wuhan.svg')
  assert.equal(previewSource('https://example.com/a.jpg', ''), 'https://example.com/a.jpg')
  for (const path of ['//example.com', '/blogs/../a.jpg', 'data:text/plain,hi', '/api/user']) {
    assert.equal(previewSource(path, ''), null)
  }
})

// 独立商家没有点评用户编号，审核人仍可区分商家申请、历史顾客申请和内容作者。
test('新店审核区分申请账号来源', () => {
  assert.equal(applicant('shops', { merchantUsername: 'shop88' }), '商家账号 shop88')
  assert.equal(applicant('shops', { authorId: 23 }), '顾客账号 #23')
  assert.equal(applicant('blogs', { authorId: 23 }), '作者 #23')
  assert.equal(applicant('shops', {}), '账号信息缺失')
})
