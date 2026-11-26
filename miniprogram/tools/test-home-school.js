#!/usr/bin/env node
/**
 * QA 回归用例：首页 onShow 的选校引导时序（pages/home/index.js）。
 *
 * 用最小桩件在 Node 里加载真实 home/index.js，只替换 wx.* / getApp / getCurrentPages，
 * 断言「脏缓存 → 回落选校页」「好缓存 → 正常渲染并请求商品」「换校 → 重新拉数」等路径。
 *
 * 用法：node tools/test-home-school.js
 */
const path = require('path')
const assert = require('assert')

const HOME_PATH = path.join(__dirname, '..', 'pages', 'home', 'index.js')

/**
 * @param {{school:any, products?:any[], stackRoutes?:string[]}} opts
 */
function loadHome(opts) {
  const log = { navigateTo: [], switchTab: [], requests: [], toasts: [], navCompletions: [] }
  const home = { data: null }

  global.wx = {
    getStorageSync: () => '',
    setStorageSync: () => {},
    removeStorageSync: () => {},
    getStorageSync: k => '',
    // 真机 navigateTo 的 complete 是**异步**回调：这里只登记不立即执行，
    // 用 log.flushNav() 模拟「导航完成后」，才能验证实例标志位守卫真的生效
    navigateTo: o => {
      log.navigateTo.push(o.url)
      if (o.complete) log.navCompletions.push(o.complete)
    },
    switchTab: o => { log.switchTab.push(o.url) },
    showToast: o => { log.toasts.push(o.title) },
    request: o => {
      log.requests.push(o.url + '|' + JSON.stringify(o.data || {}))
      const body = { code: 0, data: {} }
      if (/\/products/.test(o.url)) body.data = { list: opts.products || [], hasMore: false, nextCursor: '' }
      if (/\/categories/.test(o.url)) body.data = { list: [] }
      if (/\/wanted\/new-count/.test(o.url)) body.data = { count: 0 }
      if (/\/schools\/\d+/.test(o.url)) body.data = { id: 1, onSaleCount: 5 }
      o.success && o.success({ statusCode: 200, data: body })
    },
    stopPullDownRefresh: () => {}
  }
  log.flushNav = () => { log.navCompletions.splice(0).forEach(fn => fn()) }
  const app = {
    globalData: { token: '', school: opts.school === undefined ? null : opts.school, userInfo: null },
    setSchool: s => { app.globalData.school = s; return s },
    setToken: () => {}
  }
  global.getApp = () => app
  const stack = (opts.stackRoutes || ['pages/home/index']).map(r => ({ route: r }))
  global.getCurrentPages = () => stack

  let pageCfg = null
  global.Page = cfg => { pageCfg = cfg }
  delete require.cache[require.resolve(HOME_PATH)]
  delete require.cache[require.resolve(path.join(__dirname, '..', 'utils', 'request.js'))]
  require(HOME_PATH)
  assert.ok(pageCfg, 'home/index.js 未调用 Page()')

  // 造一个「页面实例」：data 深拷贝自 data 定义，setData 浅合并（与真机一致到够用）
  const inst = Object.create(pageCfg)
  inst.data = JSON.parse(JSON.stringify(pageCfg.data))
  inst.setData = function (patch) { Object.assign(inst.data, patch) }
  inst.getTabBar = () => null
  return { inst, app, log, stack }
}

let pass = 0
const failures = []
const queue = []
/** 用例注册后串行执行，await tick() 用于冲刷 api 的 Promise 微任务 */
function test(name, fn) { queue.push({ name, fn }) }
function group(title) { queue.push({ name: title, header: true }) }
function tick() { return new Promise(r => setTimeout(r, 0)) }

async function runAll() {
  for (const { name, fn, header } of queue) {
    if (header) { console.log('\n' + name); continue }
    try {
      await fn()
      pass++
      console.log('  ✓ ' + name)
    } catch (e) {
      failures.push({ name, msg: e.message })
      console.log('  ✗ ' + name + '\n      ' + e.message)
    }
  }
  console.log('\n---------------------------------------------')
  console.log(`通过 ${pass} · 失败 ${failures.length}`)
  if (failures.length) {
    failures.forEach(f => console.log('  ✗ ' + f.name + ' :: ' + f.msg))
    process.exit(1)
  }
}

// ----------------------------------------------------------------
group('[A] 未选校（脏缓存已被 onLaunch 清成 null）')

test('onShow：schoolName 保持空、回落选校页、不发任何请求', () => {
  const { inst, log } = loadHome({ school: null })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '')
  assert.deepStrictEqual(log.navigateTo, ['/pages/school-select/index'])
  assert.deepStrictEqual(log.requests, [], '未选校不应请求 /products（会打无校列表）')
  assert.strictEqual(inst.data.loading, true, 'loading 保持骨架态，不显示旧数据')
})

test('school = {} （历史脏对象未清理的兜底）→ 同样回落选校页', () => {
  const { inst, log } = loadHome({ school: {} })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '')
  assert.deepStrictEqual(log.navigateTo, ['/pages/school-select/index'])
  assert.deepStrictEqual(log.requests, [])
})

// P2-1：注销 / setSchool(null) 后回首页，未选校分支必须先清场，
// 否则会露出「选择学校 + 上一所学校商品 + 错校在售数」的混合态
test('未选校分支清场：上一所学校的商品 / 在售数 / 分页游标全部清空', () => {
  const { inst } = loadHome({ school: null })
  Object.assign(inst.data, {
    schoolName: '北京大学',
    products: [{ id: 1, title: '北大旧商品' }, { id: 2, title: '北大旧商品2' }],
    cursor: 'c-9',
    hasMore: false,
    loading: false,
    error: true,
    onSaleCount: 12,
    countText: '本校在售 12'
  })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '')
  assert.deepStrictEqual(inst.data.products, [], '旧校商品必须清空')
  assert.strictEqual(inst.data.cursor, '', '分页游标必须清空（否则带上旧校 cursor）')
  assert.strictEqual(inst.data.hasMore, true)
  assert.strictEqual(inst.data.loading, true, '回到骨架态，不显示旧内容')
  assert.strictEqual(inst.data.error, false)
  assert.strictEqual(inst.data.onSaleCount, 0)
  assert.strictEqual(inst.data.countText, '本校在售', '错校在售数文案必须复位')
})

test('防重复压栈：栈顶已是 school-select 时不再 navigateTo', () => {
  const { inst, log } = loadHome({ school: null, stackRoutes: ['pages/home/index', 'pages/school-select/index'] })
  inst.onShow()
  assert.deepStrictEqual(log.navigateTo, [], '栈顶是选校页时不应重复压栈')
})

// 原用例「已知风险：两次 onShow 压两层」已随 P3-3 修复改写：
// 守卫从「栈顶 route」换成「实例标志位 + navigateTo.complete 复位」，断言随之反转。
test('防重压栈：同一 tick 内连续两次 onShow 只压一层（实例标志位生效）', () => {
  const { inst, log } = loadHome({ school: null })
  inst.onShow()
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 1, '导航完成前第二次 onShow 必须被挡住')
  assert.deepStrictEqual(log.navigateTo, ['/pages/school-select/index'])
})

test('守卫不锁死：navigateTo complete 之后可再次引导选校（清校 → 回首页场景）', () => {
  const { inst, log } = loadHome({ school: null })
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 1)
  log.flushNav()            // 模拟小程序导航完成 -> complete 回调复位标志位
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 2, 'complete 之后入口必须恢复可用')
})

test('goSchool（点顶部校名）复用同一守卫，且带 from=profile', () => {
  const { inst, log } = loadHome({ school: { id: 3, name: '北京大学' } })
  inst.goSchool()
  inst.goSchool()           // 快速双击
  assert.deepStrictEqual(log.navigateTo, ['/pages/school-select/index?from=profile'], '双击只压一层且保留 from=profile')
})

// ----------------------------------------------------------------
group('[B] 已选校（好缓存）')

test('onShow：schoolName 渲染为校名、请求商品与在售数', () => {
  const { inst, log } = loadHome({
    school: { id: 3, name: '北京大学' },
    products: [{ id: 1, title: 'A', price: '10.00', cover: '/mk/upload/a.png', createTime: '2026-10-27T10:00:00' }]
  })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '北京大学')
  assert.deepStrictEqual(log.navigateTo, [])
  const urls = log.requests.map(r => r.split('|')[0])
  assert.ok(urls.some(u => /\/products/.test(u)), '应请求商品列表')
  assert.ok(urls.some(u => /\/schools\/3$/.test(u)), '应请求本校在售数 /schools/3')
})

test('游客态：/products 注入 guestSchoolId=3（按校过滤未被破坏）', () => {
  const { inst, log } = loadHome({ school: { id: 3, name: '北京大学' } })
  inst.onShow()
  const req = log.requests.find(r => /\/products/.test(r))
  assert.ok(/guestSchoolId=3/.test(req), '应注入 guestSchoolId，实际: ' + req)
})

test('登录态：/products 不注入 guestSchoolId（后端以 token 为准）', () => {
  const { inst, app, log } = loadHome({ school: { id: 3, name: '北京大学' } })
  app.globalData.token = 'tk'
  inst.onShow()
  const req = log.requests.find(r => /\/products/.test(r))
  assert.ok(!/guestSchoolId/.test(req), '登录态不应带 guestSchoolId，实际: ' + req)
})

// ----------------------------------------------------------------
group('[C] 换校 / 选校回来的时序')

test('选校返回（onShow 第二次触发）：校名更新 + 静默刷新不闪骨架', () => {
  const { inst, app, log } = loadHome({ school: null })
  inst.onShow()
  // 用户在选校页选完：setSchool 生效后再回首页
  app.setSchool({ id: 7, name: '清华大学' })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '清华大学')
  assert.strictEqual(log.navigateTo.length, 1, '选完校不应再弹选校页')
  const schoolReqs = log.requests.filter(r => /\/schools\/7/.test(r))
  assert.strictEqual(schoolReqs.length, 1, '应请求新校 /schools/7 的在售数')
})

test('换校场景：静默刷新期间旧校商品仍在 data（loading 未被置 true）', async () => {
  const { inst } = loadHome({
    school: { id: 3, name: '北京大学' },
    products: [{ id: 1, title: '北大旧商品', price: '1', cover: '', createTime: null }]
  })
  inst.onShow()
  await tick()
  assert.strictEqual(inst.data.products.length, 1, '首屏应拿到商品')
  inst.onShow()
  // 设计如此（silent 刷新不闪骨架），记录：换校瞬间会短暂显示上一所学校商品
  assert.strictEqual(inst.data.loading, false, '已有内容时 silent=true，loading 不为 true')
})

runAll()
