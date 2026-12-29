import assert from 'node:assert/strict'
import test from 'node:test'
import { prepareImage } from './src/utils/imageUpload.ts'

test('原图超过 10 MB 时在解码之前拒绝', async () => {
  await assert.rejects(prepareImage({ type: 'image/png', size: 10 * 1024 * 1024 + 1 }, 'blog'), /10 MB/)
})

// 模拟首轮编码多出一个字节，第二轮恰好达标，验证裁剪范围、重试和资源释放。
for (const [kind, kb, rect] of [
  ['avatar', 50, [500, 0, 1000, 1000, 0, 0, 320, 320]],
  ['blog', 300, [0, 0, 2000, 1000, 0, 0, 1600, 800]],
]) {
  test(kind + ' 压缩到指定限额才可提交', async t => {
    let closed = false
    let attempts = 0
    const bitmap = { width: 2000, height: 1000, close() { closed = true } }
    const canvas = {
      getContext: () => ({
        fillRect() {},
        drawImage(_, ...args) { assert.deepEqual(args, rect) },
      }),
      toBlob(resolve, type) {
        const size = kb * 1024 + (attempts++ === 0 ? 1 : 0)
        resolve(new Blob([new Uint8Array(size)], { type }))
      },
    }
    globalThis.createImageBitmap = async () => bitmap
    globalThis.document = { createElement: () => canvas }
    t.after(() => { delete globalThis.createImageBitmap; delete globalThis.document })
    const result = await prepareImage(new File([], 'a.webp', { type: 'image/webp' }), kind)
    assert.equal(result.type, 'image/jpeg')
    assert.equal(result.size, kb * 1024)
    assert.equal(attempts, 2)
    assert.equal(closed, true)
  })
}
