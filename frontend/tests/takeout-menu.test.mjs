import assert from 'node:assert/strict'
import test from 'node:test'
import { addMenuSelection } from '../apps/takeout-app/src/components/menu-state.ts'

// 模拟详情弹窗的信号和慢请求，手动控制购物袋写入完成的时机。
function startAdd() {
  const item = { key: 'dish:1', flavors: [{ id: 7 }] }
  const selected = { value: item }
  const options = { value: ['微辣'] }
  const drinks = { value: ['茶'] }
  const request = Promise.withResolvers()
  const pending = addMenuSelection(selected, options, drinks, async (product, flavors, beverages) => {
    assert.equal(product, item)
    assert.deepEqual(flavors, [{ groupId: 7, value: '微辣' }])
    assert.deepEqual(beverages, ['茶'])
    return request.promise
  })
  return { selected, options, drinks, item, finish: async ok => { request.resolve(ok); await pending } }
}

test('加购结果只关闭未变更且成功提交的详情', async () => {
  for (const ok of [true, false]) {
    const state = startAdd()
    await state.finish(ok)
    assert.equal(state.selected.value, ok ? null : state.item)
  }
})

test('加购期间关闭后打开另一商品或重开同一商品，旧响应保留新弹窗', async () => {
  for (const same of [false, true]) {
    const state = startAdd()
    state.selected.value = null
    const next = same ? state.item : { key: 'dish:2', flavors: [] }
    state.selected.value = next
    state.options.value = []
    state.drinks.value = []
    await state.finish(true)
    assert.equal(state.selected.value, next)
  }
})

test('加购期间重新选择口味或饮品，保留新的选择', async () => {
  for (const field of ['options', 'drinks']) {
    const state = startAdd()
    state[field].value = [field === 'options' ? '中辣' : '咖啡']
    await state.finish(true)
    assert.equal(state.selected.value, state.item)
  }
})
