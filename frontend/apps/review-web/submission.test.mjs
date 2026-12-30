import assert from 'node:assert/strict'
import test from 'node:test'
import { renderPage } from './render-page.mjs'

// 模拟同一用户名下同时存在已开店铺和两种申请，编号可能重合。
test('个人中心和管理页显示本人店铺，仅通过后提供详情和管理入口', async t => {
  const { server, client, render } = await renderPage(t)
  const { Profile } = await server.ssrLoadModule('/src/pages/user/ProfilePage.tsx')
  const { MerchantShopsPage } = await server.ssrLoadModule('/src/pages/user/MerchantShopsPage.tsx')
  client.setQueryData(['/merchant/shops'], [])
  assert.match(render(MerchantShopsPage), /还没有店铺或申请记录/)
  // 没有关联历史的顾客只有一个入口，旧店管理与独立账号不会混在一起。
  client.setQueryData(['/merchant-applications', undefined, 1], { records: [], total: 0 })
  const first = render(Profile, '/profile?tab=merchant')
  assert.equal(first.match(/href="http:\/\/127\.0\.0\.1:5175\/#\/register">商家入驻/g)?.length, 1)
  assert.doesNotMatch(first, /管理已有店铺|历史外卖申请|商家登录|注册商家/)
  client.setQueryData(['/merchant/shops'], [
    { id: 1, state: 2, name: '新店' },
    { id: 2, state: 3, name: '重复店', reason: '地址重复' },
    { id: 1, state: 0, name: '老店' },
  ])
  for (const page of [Profile, MerchantShopsPage]) {
    const html = render(page, '/profile?tab=merchant')
    assert.match(html, /href="http:\/\/127\.0\.0\.1:5175\/#\/register">商家入驻/)
    assert.doesNotMatch(html, /创建 Life 店铺/)
    assert.match(html, /新店.*待审核.*重复店.*已驳回.*地址重复.*老店.*已通过/)
    assert.doesNotMatch(html, /还没有店铺或申请记录/)
    assert.equal(html.match(/href="\/shops\/1"/g)?.length, 1)
    assert.doesNotMatch(html, /href="\/shops\/2"/)
    if (page === MerchantShopsPage) {
      assert.equal(html.match(/>维护资料</g)?.length, 1)
      assert.equal(html.match(/>查看或申请外卖服务</g)?.length, 1)
    } else assert.match(html, /管理已有店铺/)
  }
})

// 作者能查看提交状态，未公开笔记不提供详情和互动入口。
test('我的笔记显示待审和驳回状态', async t => {
  const { server, client, render } = await renderPage(t)
  const { Profile } = await server.ssrLoadModule('/src/pages/user/ProfilePage.tsx')
  client.setQueryData(['/blog/of/me', {}], { pages: [[
    { id: 1, hidden: 2, title: '新笔记', images: '/a.jpg' },
    { id: 2, hidden: 3, title: '旧笔记', images: '/b.jpg' },
  ]], pageParams: [1] })
  const html = render(Profile, '/profile?tab=posts')
  assert.match(html, /新笔记.*待审核.*旧笔记.*已驳回/)
  assert.doesNotMatch(html, /href="\/posts\//)
})

// 直接渲染商家注册和顾客旧店维护共用的空表单，避免经纬度和图片路径重新成为手填项。
test('开店只要求基本资料与分级地址，允许跳过定位与照片', async t => {
  const { server, client, render } = await renderPage(t)
  const { ShopForm } = await server.ssrLoadModule('/src/pages/user/MerchantShopsPage.tsx')
  client.setQueryData(['/merchant/shops', 'categories'], [{ id: 1, name: '美食' }])
  const { createElement } = await import('react')
  const { empty } = await server.ssrLoadModule('/src/components/merchant/ShopFields.tsx')
  const html = render(() => createElement(ShopForm, { id: 1, original: empty, close() {} }))
  assert.match(html, /店铺名称.*经营分类.*美食.*省份.*城市.*区 \/ 县.*详细地址/)
  assert.equal(html.match(/>必填</g)?.length, 6)
  assert.equal(html.match(/>选填</g)?.length, 4)
  assert.match(html, /使用当前位置/)
  assert.match(html, /type="file"[^>]*multiple/)
  assert.doesNotMatch(html, /经度|纬度|name="(x|y|images)"|type="file"[^>]*required/)
  assert.match(html, /pattern="\.\*\\S\.\*"/)
})

// 直辖市合并市辖区和县，省直管县级市不保存行政分组名。
test('区划支持直辖市、普通城市、直管县级市与旧商圈', async t => {
  const { server } = await renderPage(t)
  const { matchCity, cityName } = await server.ssrLoadModule('/src/utils/shopRegions.ts')
  const wuhan = matchCity('武汉', '洪山区')
  assert.equal(wuhan.province[1], '湖北省')
  assert.ok(wuhan.item[2].some(d => d[1] === '洪山区'))
  assert.equal(cityName(matchCity('天津市', '和平区').item[1]), '天津')
  assert.ok(matchCity('重庆', '渝中区').item[2].some(d => d[1] === '城口县'))
  assert.equal(matchCity('仙桃', '仙桃市').item[1], '仙桃市')
  assert.equal(matchCity('武汉', '水塔街').item[1], '武汉市')
  assert.equal(matchCity('', ''), undefined)
})

// 回填历史商圈与已有照片，店主无需重新选择所在地或上传图片。
test('维护旧店保留商圈、定位与照片，无图详情隐藏轮播', async t => {
  const { server, client, render } = await renderPage(t)
  const { createElement } = await import('react')
  const { ShopForm } = await server.ssrLoadModule('/src/pages/user/MerchantShopsPage.tsx')
  const { Gallery } = await server.ssrLoadModule('/src/components/common/Gallery.tsx')
  client.setQueryData(['/merchant/shops', 'categories'], [{ id: 1, name: '美食' }])
  const original = {
    name: '旧店', typeId: 1, images: '/wuhan.svg', city: '武汉', area: '水塔街',
    address: '江汉路 1 号', x: 114.2, y: 30.5,
  }
  const html = render(() => createElement(ShopForm, { id: 1, original, close() {} }))
  assert.match(html, /selected="">湖北省.*selected="">武汉市.*selected="">水塔街（原商圈）/)
  assert.match(html, /移除定位/)
  assert.match(html, /src="\/wuhan.svg"/)
  assert.match(html, /移除第 1 张照片/)
  const blank = render(() => createElement(Gallery, { title: '新店', images: '', grid: true }))
  assert.match(blank, /暂无照片/)
  assert.doesNotMatch(blank, /<button|<img/)
})

// 时段可留空，跨天明确显示次日，复杂历史文本不能被两个时间框截断。
test('开店支持时间选择、跨天、全天和旧店分段说明', async t => {
  const { server, render } = await renderPage(t)
  const { createElement } = await import('react')
  const { ShopHours, readHours, formatHours } = await server.ssrLoadModule('/src/components/merchant/ShopHours.tsx')
  const show = value => render(() => createElement(ShopHours, { value }))
  assert.equal(show('').match(/type="time"/g)?.length, 2)
  assert.doesNotMatch(show(''), /required/)
  assert.equal(formatHours('', ''), '')
  assert.throws(() => formatHours('', '18:00'), /同时填写/)
  assert.throws(() => formatHours('08:00', '08:00'), /相同/)
  assert.equal(formatHours('09:00', '18:30'), '09:00-18:30')
  const night = formatHours('18:30', '01:15')
  assert.equal(night, '18:30-次日01:15')
  assert.deepEqual(readHours(night), { mode: 'range', start: '18:30', end: '01:15' })
  assert.match(show(night), /开门时间.*18:30.*打烊时间.*次日.*01:15/)
  assert.match(show('24小时营业'), /value="all" selected=""/)
  assert.match(show('午市及晚市，周一休息'), /value="午市及晚市，周一休息"/)
})

// 跨站跳转只使用站点地址，顾客账号的路径、参数和锚点都不会进入商家站。
test('商家入口适配本地、容器、双域名及自定义商家站', async t => {
  const { server, render } = await renderPage(t)
  const { Login } = await server.ssrLoadModule('/src/pages/auth/LoginPage.tsx')
  assert.match(render(Login), /href="http:\/\/127\.0\.0\.1:5175\/#\/register">商家入驻/)
  const { merchantOrigin } = await server.ssrLoadModule('/src/components/merchant/MerchantRegistration.tsx')
  assert.equal(merchantOrigin(new URL('http://localhost:5173/profile?tab=merchant'), ''), 'http://localhost:5175')
  assert.equal(merchantOrigin(new URL('http://127.0.0.1:18080'), ''), 'http://127.0.0.1:18082')
  assert.equal(merchantOrigin(new URL('http://127.0.0.1:8080'), ''), 'http://127.0.0.1:8082')
  const site = new URL('https://life.example.org/profile?tab=merchant#more')
  assert.equal(merchantOrigin(site, ''), 'https://admin.example.org')
  assert.equal(merchantOrigin(site, 'http://wrong.example.org'), 'https://admin.example.org')
  assert.equal(merchantOrigin(site, 'https://shop.example.org/'), 'https://shop.example.org')
})

// 注册与编辑均只提取公开资料，避免账号字段混入店铺提交。
test('店铺资料去除名称首尾空格，排除登录字段并保留跨日时段', async t => {
  const { server } = await renderPage(t)
  const { readProfile } = await server.ssrLoadModule('/src/components/merchant/ShopFields.tsx')
  const form = new FormData()
  const fields = {
    name: '  Life 店  ', city: '武汉', area: '洪山区', address: '测试路', typeId: '1',
    hoursMode: 'range', opens: '18:00', closes: '03:00', username: 'test', password: 'ignored',
  }
  for (const [key, value] of Object.entries(fields)) form.set(key, value)
  assert.deepEqual(readProfile(form), {
    name: 'Life 店', typeId: 1, city: '武汉', area: '洪山区', address: '测试路',
    images: '', avgPrice: null, openHours: '18:00-次日03:00',
  })
  form.set('name', '   ')
  assert.throws(() => readProfile(form), /店名/)
})
