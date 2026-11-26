const assert = require('node:assert/strict')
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

test('技能筛选第一页无命中时可继续翻页，并可直达技能表单', async () => {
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
  wanted.goPublish()
  assert.match(calls.at(-1).url, /publish-wanted\/index\?choose=1&kind=skill/)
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
