const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const test = require('node:test')

const configPath = require.resolve('../utils/config')
const requestPath = require.resolve('../utils/request')
const appPath = require.resolve('../app')
const seed = [
  ['mk_token', 'saved-token'],
  ['mk_school', { id: 4, name: '萍乡学院' }],
  ['mk_logged_explicit', '1'],
  ['mk_phone_checked', '1'],
  ['mk_search_history', ['日常联调搜索']]
]

function start({ platform = 'devtools', version = 'develop', query = {}, respond = () => ({}) } = {}) {
  for (const file of [configPath, requestPath, appPath]) delete require.cache[file]
  const storage = new Map(seed)
  const calls = []
  let app
  global.wx = {
    getDeviceInfo: () => ({ platform }),
    getAccountInfoSync: () => ({ miniProgram: { envVersion: version } }),
    getStorageSync: key => storage.get(key),
    setStorageSync: (key, value) => storage.set(key, value),
    removeStorageSync: key => storage.delete(key),
    request: options => {
      const url = new URL(options.url)
      calls.push({ url, options })
      options.success({
        statusCode: 200,
        data: { code: 0, data: respond(url.pathname.replace('/mk/api', ''), url.searchParams) }
      })
    },
    login: () => { throw new Error('演示登录调用了真实微信登录') },
    showToast: () => {},
    navigateTo: options => { calls.push(options) }
  }
  global.App = options => { app = options }
  global.getApp = () => app
  require(appPath)
  app.onLaunch({ query })
  return { app, storage, calls, request: require(requestPath) }
}

function page(file) {
  let definition
  global.Page = options => { definition = options }
  const id = require.resolve(file)
  delete require.cache[id]
  require(id)
  return {
    ...definition,
    data: JSON.parse(JSON.stringify(definition.data)),
    setData(values) { Object.assign(this.data, values) }
  }
}

test('演示启动、登录、退出和换校与真实凭证和持久缓存隔离', async () => {
  const context = start({
    query: { demo: '1', guest: '1' },
    respond: path => path === '/auth/login'
      ? { token: 'xiaoduangong-demo-1', user: { nickname: '小弓同学' } }
      : { hasPhone: true }
  })
  const { app, request, calls, storage } = context
  assert.equal(app.globalData.demoMode, true)
  assert.equal(app.globalData.token, '')
  assert.equal(app.globalData.school.id, 1)
  await request.explicitLogin()
  assert.equal(await request.requireLogin(), true)
  app.setSchool({ id: 2, name: '清华大学' })
  const search = page('../pages/search/index')
  search.onLoad()
  search.saveHistory('演示关键词')
  assert.deepEqual(app.globalData.demoSearchHistory, ['演示关键词'])
  assert.deepEqual(storage.get('mk_search_history'), ['日常联调搜索'])
  request.clearAuth()
  app.setSchool(null)
  assert.deepEqual([...storage], seed)
  assert.ok(calls.every(call => call.url.origin === 'http://127.0.0.1:18083'))
  assert.equal(calls[0].options.header.Authorization, '')
  assert.equal(calls[1].options.header.Authorization, 'Bearer xiaoduangong-demo-1')
})

test('普通编译以及真机和体验版误带演示参数时沿用原服务', async () => {
  for (const scenario of [
    { url: 'http://127.0.0.1:18082' },
    { platform: 'ios', query: { demo: '1' }, url: 'https://hyfastservice.com' },
    { version: 'trial', query: { demo: '1' }, url: 'https://hyfastservice.com' }
  ]) {
    const { app, request, calls } = start(scenario)
    assert.equal(app.globalData.demoMode, false)
    assert.equal(app.globalData.school.id, 4)
    await request.api.get('/categories')
    assert.equal(calls[0].url.origin, scenario.url)
    assert.equal(calls[0].options.header.Authorization, 'Bearer saved-token')
  }
})

test('技能筛选第一页无命中时可继续翻页', async () => {
  const { calls } = start({
    query: { demo: '1' },
    respond: (path, params) => path === '/wanted' ? (
      params.get('cursor') === 'next'
        ? { list: [{ id: '2', title: '剪短片', categoryName: '视频剪辑' }], hasMore: false }
        : { list: [{ id: '1', title: '找教材', categoryName: '教材书籍' }], hasMore: true, nextCursor: 'next' }
    ) : {}
  })
  const wanted = page('../pages/wanted/index')
  wanted.setData({ categories: [{ id: '6', name: '视频剪辑' }, { id: '2', name: '教材书籍' }] })
  wanted.onType({ currentTarget: { dataset: { type: 'skill' } } })
  await new Promise(setImmediate)
  assert.deepEqual(wanted.data.list, [])
  assert.equal(wanted.data.hasMore, true)
  assert.equal(wanted.data.filteredCategories.length, 1)
  wanted.loadMore()
  await new Promise(setImmediate)
  assert.equal(wanted.data.list[0].id, '2')
  assert.equal(wanted.data.hasMore, false)
  assert.equal(calls.at(-1).url.searchParams.get('cursor'), 'next')
})

test('搜索无结果后的发布入口保留关键词和分类', async () => {
  const { calls } = start({ query: { demo: '1' } })
  const search = page('../pages/search/index')
  search.setData({ activeKw: '投影仪 & 幕布', categoryId: '1' })
  search.goPublishWanted()
  const transfer = new URL(calls.at(-1).url, 'http://127.0.0.1')
  assert.equal(transfer.pathname, '/pages/publish-wanted/index')
  assert.equal(transfer.searchParams.get('kw'), '投影仪 & 幕布')
  assert.equal(transfer.searchParams.get('categoryId'), '1')
})

test('找同学从筛选开始，缺少技能分类时仍可从发布页打开技能表单', async () => {
  const { calls } = start({ respond: path => path === '/categories' ? [{ id: 2, name: '教材' }] : {} })
  const publishMarkup = readFileSync(join(__dirname, '../pages/publish/index.wxml'), 'utf8')
  const wantedMarkup = readFileSync(join(__dirname, '../pages/wanted/index.wxml'), 'utf8')
  assert.match(publishMarkup, /<button class="publish-choice"[^>]*data-kind="skill"/)
  assert.match(wantedMarkup, /^<view[^>]*\bclass="page has-tabbar wanted-page">\s*<view class="wanted-types"/)
  assert.doesNotMatch(wantedMarkup, /bindtap="goPublish"|发需求/)
  assert.match(wantedMarkup, /底部「发布」/)
  assert.doesNotMatch(wantedMarkup, /skillAvailable/)

  const publish = page('../pages/publish/index')
  publish.openWantedForm({ currentTarget: { dataset: { kind: 'skill' } } })
  const form = page('../pages/publish-wanted/index')
  form.onLoad(Object.fromEntries(new URL(calls.at(-1).url, 'http://127.0.0.1').searchParams))
  await new Promise(setImmediate)
  assert.equal(form.data.allowKindChoice, false)
  assert.equal(form.data.skill, true)
  assert.deepEqual(form.data.categories, [])
  assert.equal(form.data.categoryError, false)

  const generalForm = page('../pages/publish-wanted/index')
  generalForm.onLoad({ choose: '1' })
  await new Promise(setImmediate)
  assert.equal(generalForm.data.allowKindChoice, true)
  generalForm.onKind({ currentTarget: { dataset: { kind: 'skill' } } })
  assert.equal(generalForm.data.skill, true)
  assert.deepEqual(generalForm.data.categories, [])
})

test('发布页的三个入口默认样式相同，按下时使用相同反馈并打开对应表单', () => {
  const { calls } = start()
  const markup = readFileSync(join(__dirname, '../pages/publish/index.wxml'), 'utf8')
  const choices = markup.match(/<button class="publish-choice[^>]*>/g) || []
  assert.equal(choices.length, 3)
  for (const choice of choices) {
    assert.ok(choice.includes('class="publish-choice"'))
    assert.ok(choice.includes('hover-class="publish-choice-pressed"'))
  }

  const publish = page('../pages/publish/index')
  assert.equal(publish.data.formOpen, false)
  for (const kind of ['item', 'skill']) {
    publish.openWantedForm({ currentTarget: { dataset: { kind } } })
    assert.equal(calls.at(-1).url, `/pages/publish-wanted/index?kind=${kind}`)
  }
  publish.setData({ categories: [{ id: 2, name: '教材' }] })
  publish.openProductForm()
  assert.equal(publish.data.formOpen, true)
})

test('本地联调的技能分类进入需求表单，闲置发布和普通搜索只列物品分类', async () => {
  const catalog = [{ id: 2, name: '教材' }, { id: 11, name: '视频剪辑' }, { id: 12, name: 'PPT 排版' }]
  start({ respond: path => {
    if (path === '/categories') return catalog
    if (path === '/products/40') return { categoryId: 11, title: '旧数据', price: 30 }
    return {}
  } })
  const form = page('../pages/publish-wanted/index')
  const publish = page('../pages/publish/index')
  const search = page('../pages/search/index')
  form.onLoad({ kind: 'skill', categoryId: '12', choose: '1' })
  publish.onLoad()
  search.onLoad()
  await new Promise(setImmediate)
  assert.deepEqual(form.data.categories, catalog.slice(1))
  assert.equal(form.data.catIndex, 1)
  assert.deepEqual(publish.data.categories, catalog.slice(0, 1))
  assert.deepEqual(search.data.categories.map(item => item.name), ['全部分类', '教材'])

  publish.onLoad({ id: '40' })
  await new Promise(setImmediate)
  assert.equal(publish.data.categories[publish.data.catIndex].id, 11)
})
