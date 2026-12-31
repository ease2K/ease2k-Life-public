import assert from 'node:assert/strict'
import test from 'node:test'
import axios from 'axios'
import { InfiniteQueryObserver, QueryObserver } from '@tanstack/react-query'
import { renderPage } from './render-page.mjs'

// 仅替换 HTTP 传输，保留应用的请求封装和 TanStack Query 取消、分页及缓存行为。
async function setup(t) {
  const { server } = await renderPage(t)
  const { client, session } = await server.ssrLoadModule('/src/api/request.ts')
  const actions = await server.ssrLoadModule('/src/api/blogActions.ts')
  const put = Promise.withResolvers()
  const original = axios.defaults.adapter
  const calls = []
  axios.defaults.adapter = async config => {
    calls.push(config)
    const data = await put.promise
    return { config, status: 200, data: { success: true, data } }
  }
  t.after(() => {
    axios.defaults.adapter = original
    client.clear()
  })
  return { client, session, put, calls, ...actions }
}

// 模拟服务器已读取旧值，收到取消信号后依然把旧响应送回。
function delayed(client, key, value) {
  const gate = Promise.withResolvers()
  let signal
  const result = client.fetchQuery({
    queryKey: key, staleTime: 0,
    queryFn: ctx => {
      signal = ctx.signal
      return gate.promise
    },
  }).catch(error => {
    if (!signal.aborted) throw error
  })
  return {
    signal,
    async finish() {
      gate.resolve(value)
      await result
    },
  }
}

test('关注成功取消写入期间发出的旧查询，刷新共同关注和动态，不影响其他作者', async t => {
  const { client, put, blogAction, changeFollow, calls } = await setup(t)
  const key = ['/follow/or/not', 2]
  const common = ['/follow/common', 3]
  const feed = ['/blog/of/follow']
  client.setQueryData(key, false)
  client.setQueryData(common, [])
  client.setQueryData(feed, { pages: [], pageParams: [] })
  const write = changeFollow(blogAction(2, true))
  const old = delayed(client, key, false)
  const lists = [common, feed].map(k => delayed(client, k, client.getQueryData(k)))
  const other = delayed(client, ['/follow/or/not', 3], false)
  put.resolve(true)
  await write
  assert.equal(calls[0].url, '/follow/2/true')
  assert.equal(old.signal.aborted, true)
  assert.equal(other.signal.aborted, false)
  await Promise.all([old, ...lists, other].map(q => q.finish()))
  assert.equal(client.getQueryData(key), true)
  for (const k of [common, feed]) assert.equal(client.getQueryState(k).isInvalidated, true)
})

test('点赞后旧详情、榜单及三种列表不能回写，保留游标和其他笔记', async t => {
  const { client, put, blogAction, changeLike, calls } = await setup(t)
  const post = { id: 1, title: '笔记', liked: 2, isLike: false }
  const other = { id: 2, liked: 8, isLike: false }
  const state = { liked: 3, isLike: true }
  const detail = ['/blog', 1]
  const ranking = ['/blog/likes', 1]
  const feed = ['/blog/of/follow']
  const lists = [['/blog/hot', {}], ['/blog/of/me', {}]]
  const cursor = { minTime: 123, offset: 2, hasMore: true }
  client.setQueryData(detail, post)
  client.setQueryData(ranking, [])
  client.setQueryData(feed, { pages: [{ list: [post], ...cursor }], pageParams: [{}] })
  for (const key of lists) client.setQueryData(key, { pages: [[other], [post]], pageParams: [1, 2] })
  const stale = [detail, ranking, feed, ...lists].map(key => delayed(client, key, client.getQueryData(key)))
  const untouched = delayed(client, ['/blog', 2], other)
  put.resolve(state)
  await changeLike(blogAction(1, true))
  assert.equal(calls[0].url, '/blog/like/1')
  assert.deepEqual(calls[0].params, { liked: true })
  assert.ok(stale.every(q => q.signal.aborted))
  assert.equal(untouched.signal.aborted, false)
  await Promise.all([...stale, untouched].map(q => q.finish()))
  const updated = { ...post, ...state }
  assert.deepEqual(client.getQueryData(detail), updated)
  assert.equal(client.getQueryState(ranking).isInvalidated, true)
  assert.deepEqual(client.getQueryData(feed), { pages: [{ list: [updated], ...cursor }], pageParams: [{}] })
  for (const key of lists) assert.deepEqual(client.getQueryData(key), { pages: [[other], [updated]], pageParams: [1, 2] })
})

test('取消点赞打断下一页时按原页码继续加载，首屏查询也能恢复', async t => {
  const { client, put, blogAction, changeLike } = await setup(t)
  const post = { id: 1, liked: 3, isLike: true }
  const state = { liked: 2, isLike: false }
  const key = ['/blog/hot', {}]
  const detail = ['/blog', 1]
  const gate = Promise.withResolvers()
  const pages = []
  const next = [{ id: 2 }]
  let reads = 0
  client.setQueryData(key, { pages: [[post]], pageParams: [1] })
  const observer = new InfiniteQueryObserver(client, {
    queryKey: key, initialPageParam: 1, getNextPageParam: (_, all) => all.length + 1,
    queryFn: ({ pageParam }) => {
      pages.push(pageParam)
      return pages.length === 1 ? gate.promise : next
    },
  })
  const initial = new QueryObserver(client, {
    queryKey: detail,
    queryFn: () => ++reads === 1 ? gate.promise : { ...post, ...state },
  })
  t.after(observer.subscribe(() => {}))
  t.after(initial.subscribe(() => {}))
  const pending = observer.fetchNextPage()
  put.resolve(state)
  await changeLike(blogAction(1, false))
  gate.resolve([post])
  await pending
  await new Promise(resolve => setImmediate(resolve))
  assert.deepEqual(pages, [2, 2])
  assert.equal(reads, 2)
  assert.deepEqual(client.getQueryData(detail), { ...post, ...state })
  assert.deepEqual(client.getQueryData(key), { pages: [[{ ...post, ...state }], next], pageParams: [1, 2] })
})

test('切换账号后旧写请求不能覆盖新账号的数据或取消其查询', async t => {
  const { client, session, put, calls, blogAction, changeFollow, changeLike } = await setup(t)
  const a = changeFollow(blogAction(2, true))
  const b = changeLike(blogAction(1, true))
  const offline = blogAction(4, true)
  sessionStorage.removeItem = () => {}
  sessionStorage.setItem = () => {}
  session('other')
  const detail = ['/blog', 1]
  const key = ['/follow/or/not', 2]
  const current = delayed(client, key, false)
  const post = { id: 1, liked: 1, isLike: false }
  client.setQueryData(detail, post)
  put.resolve({ liked: 2, isLike: true })
  await Promise.all([a, b, changeFollow(offline), changeLike(offline)])
  assert.equal(calls.length, 2)
  assert.equal(current.signal.aborted, false)
  await current.finish()
  assert.equal(client.getQueryData(key), false)
  assert.deepEqual(client.getQueryData(detail), post)
})

test('写请求失败保留原状态，正在进行的有效刷新可正常完成', async t => {
  const { client, put, blogAction, changeFollow, changeLike } = await setup(t)
  const key = ['/follow/or/not', 2]
  const detail = ['/blog', 1]
  const old = { id: 1, liked: 4, isLike: true }
  const latest = { ...old, liked: 5 }
  client.setQueryData(key, true)
  client.setQueryData(detail, old)
  const refresh = delayed(client, detail, latest)
  const follow = changeFollow(blogAction(2, false))
  const like = changeLike(blogAction(1, false))
  put.reject(new Error('写入失败'))
  await Promise.all([assert.rejects(follow, /写入失败/), assert.rejects(like, /写入失败/)])
  assert.equal(client.getQueryData(key), true)
  assert.deepEqual(client.getQueryData(detail), old)
  assert.equal(refresh.signal.aborted, false)
  await refresh.finish()
  assert.deepEqual(client.getQueryData(detail), latest)
})
