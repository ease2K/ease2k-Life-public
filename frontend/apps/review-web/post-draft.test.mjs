import assert from 'node:assert/strict'
import test from 'node:test'
import { readDraft, reorder, photoError, uploadPhotos } from './src/utils/postDraft.ts'

test('损坏的草稿不阻塞编辑，恢复时只读取文字和商户标识', () => {
  assert.deepEqual(readDraft('{'), { title: '', content: '' })
  const shop = { id: 23, name: '早餐铺' }
  const draft = { title: '早茶', content: '虾饺', shop }
  assert.deepEqual(readDraft(JSON.stringify({ ...draft, files: ['temp'], shop: { ...shop, address: '街道' } })), draft)
  assert.equal(readDraft(JSON.stringify({ ...draft, shop: { id: -1 } })).shop, undefined)
})

test('拖入和点选使用相同的格式及数量限制，非法排序不改变原数组', () => {
  const photos = [new File([], 'a.png', { type: 'image/png' }), new File([], 'b.jpg', { type: 'image/jpeg' })]
  assert.equal(photoError(photos, 7), '')
  assert.match(photoError(photos, 8), /9/)
  assert.match(photoError([...photos, new File([], 'bad.txt')], 0), /JPG/)
  assert.equal(reorder(photos, 1, -1), photos)
  assert.deepEqual(reorder(photos, 0, 1), [photos[1], photos[0]])
})

test('第二张上传失败后更换封面重试，复用第一张并按新顺序提交', async () => {
  const photos = [new File([], 'a'), new File([], 'b'), new File([], 'c')]
  const cache = new WeakMap()
  const sent = []
  async function send(file) {
    sent.push(file.name)
    if (sent.length === 2) throw Error('断网')
    return '/' + file.name
  }
  await assert.rejects(uploadPhotos(photos, cache, send), /断网/)
  assert.deepEqual(await uploadPhotos(reorder(photos, 2, 0), cache, send), ['/c', '/a', '/b'])
  assert.deepEqual(sent, ['a', 'b', 'c', 'b'])
})
