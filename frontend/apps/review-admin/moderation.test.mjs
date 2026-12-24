import test from 'node:test'
import assert from 'node:assert/strict'
import { actions, previewSource, queuePath } from './src/moderation-data.ts'

test('相同状态值在笔记和评论中对应不同审核操作，删除不可恢复', () => {
  assert.deepEqual(actions('blogs', 1), [{ hide: false, title: '恢复' }])
  assert.deepEqual(actions('comments', 1).map(item => item.title), ['通过', '隐藏'])
  assert.deepEqual(actions('comments', 3), [])
  assert.deepEqual(actions('comments', 2), [{ hide: false, title: '恢复' }])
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
