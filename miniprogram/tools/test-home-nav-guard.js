#!/usr/bin/env node
/**
 * 首页选校入口守卫 / 跳转失败的异常路径用例（pages/home/index.js）。
 *
 * 覆盖 `_pushingSchool` 守卫在三重复位下的行为（complete / 1s watchdog / onHide），
 * 以及 `navigateTo.fail` 的兜底落态：
 *   1) complete 永不到达 → watchdog 是否复位（不再永久哑火）
 *   2) navigateTo fail + complete → 复位、能否重试、落态是否正确
 *   3) 页面栈满 → 首页是否停在可自救的错误态（而不是无限骨架）
 *   4) 已有学校时点校名切校失败 → 不得把已渲染内容切成错误页
 *
 * 用法：node tools/test-home-nav-guard.js
 */
const path = require('path')
const assert = require('assert')

const HOME_PATH = path.join(__dirname, '..', 'pages', 'home', 'index.js')
// 定时器桩要基于真正的原始实现（每个用例都会重新桩一次，避免套娃）
const REAL_SET_TIMEOUT = global.setTimeout
const REAL_CLEAR_TIMEOUT = global.clearTimeout

/**
 * @param {{school:any, navMode?:'never'|'fail'|'ok'|'sync', products?:any[]}} opts
 */
function loadHome(opts) {
  const navMode = opts.navMode || 'ok'
  const log = { navigateTo: [], toasts: [], requests: [], completions: [], timers: [] }
  log.flushNav = () => { log.completions.splice(0).forEach(fn => fn()) }
  // PUSH_GUARD_MS(1s) 的 watchdog 不真等：登记 → 用例里 log.flushTimers() 手动放行
  let seq = 0
  global.setTimeout = fn => { const id = ++seq; log.timers.push({ id, fn }); return id }
  global.clearTimeout = id => { log.timers = log.timers.filter(t => t.id !== id) }
  log.flushTimers = () => { log.timers.splice(0).forEach(t => t.fn()) }
  log.restoreTimers = () => { global.setTimeout = REAL_SET_TIMEOUT; global.clearTimeout = REAL_CLEAR_TIMEOUT }
  global.wx = {
    getStorageSync: () => '',
    setStorageSync: () => {},
    removeStorageSync: () => {},
    navigateTo: o => {
      log.navigateTo.push(o.url)
      if (navMode === 'never') return          // 回调全部丢失
      if (navMode === 'fail') {
        o.fail && o.fail({ errMsg: 'navigateTo:fail page limit exceeded' })
        o.complete && o.complete({ errMsg: 'navigateTo:fail page limit exceeded' })
        return
      }
      if (navMode === 'sync') {                 // complete 同步回调（最坏情况：保护窗口≈0）
        o.success && o.success({})
        o.complete && o.complete({})
        return
      }
      // 默认真机口径：成功回调异步到达，complete 由 flushNav() 手动放行
      o.success && o.success({})
      if (o.complete) log.completions.push(o.complete)
    },
    switchTab: () => {},
    showToast: o => { log.toasts.push(o.title) },
    request: o => {
      log.requests.push(o.url)
      const body = { code: 0, data: {} }
      if (/\/products/.test(o.url)) body.data = { list: opts.products || [], hasMore: false, nextCursor: '' }
      if (/\/categories/.test(o.url)) body.data = { list: [] }
      if (/\/wanted\/new-count/.test(o.url)) body.data = { count: 0 }
      if (/\/schools\/\d+/.test(o.url)) body.data = { id: 1, onSaleCount: 5 }
      o.success && o.success({ statusCode: 200, data: body })
    },
    stopPullDownRefresh: () => {}
  }
  const app = {
    globalData: { token: '', school: opts.school === undefined ? null : opts.school, userInfo: null },
    setSchool: s => { app.globalData.school = s; return s },
    setToken: () => {}
  }
  global.getApp = () => app
  global.getCurrentPages = () => [{ route: 'pages/home/index' }]

  let pageCfg = null
  global.Page = cfg => { pageCfg = cfg }
  delete require.cache[require.resolve(HOME_PATH)]
  delete require.cache[require.resolve(path.join(__dirname, '..', 'utils', 'request.js'))]
  require(HOME_PATH)

  const inst = Object.create(pageCfg)
  inst.data = JSON.parse(JSON.stringify(pageCfg.data))
  inst.setData = function (patch) { Object.assign(inst.data, patch) }
  inst.getTabBar = () => null
  return { inst, app, log }
}

let pass = 0
const failures = []
function test(name, fn) {
  try { fn(); pass++; console.log('  ✓ ' + name) } catch (e) {
    failures.push({ name, msg: e.message })
    console.log('  ✗ ' + name + '\n      ' + e.message)
  }
}

console.log('\n[A] navigateTo 回调丢失（complete 永不回来）')

// 原用例断言「标志位永久 true、goSchool 不再导航」（= 修复前的现状）；
// P2-a 修复后语义反转：watchdog 到点必须自动复位，入口不能哑火。
test('complete 不回调时 watchdog(1s) 复位 → goSchool 能再次导航（P2-a 修复）', () => {
  const { inst, log } = loadHome({ school: null, navMode: 'never' })
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 1, '首次仍会尝试导航')
  inst.onShow()
  inst.goSchool()          // 用户手动点顶部校名
  assert.strictEqual(log.navigateTo.length, 1, '回调丢失期间（1s 内）仍应挡住重复压栈')
  assert.strictEqual(inst._pushingSchool, true, '此时标志位仍为 true')
  log.flushTimers()        // 模拟 1s watchdog 到点
  assert.strictEqual(inst._pushingSchool, false, 'watchdog 必须复位，否则入口永久哑火')
  inst.goSchool()
  assert.strictEqual(log.navigateTo.length, 2, '复位后点校名应能再次导航')
  log.restoreTimers()
})

test('onHide 复位：导航成功离开首页即刻归零（最可靠的复位点）', () => {
  const { inst, log } = loadHome({ school: null, navMode: 'never' })
  inst.onShow()
  assert.strictEqual(inst._pushingSchool, true)
  inst.onHide()            // 真机：navigateTo 成功必然触发 onHide
  assert.strictEqual(inst._pushingSchool, false, 'onHide 必须复位（不依赖 complete 回调）')
  inst.goSchool()
  assert.strictEqual(log.navigateTo.length, 2, 'onHide 之后入口可用')
  log.restoreTimers()
})

test('（对照）只要能等到 complete，入口即可恢复', () => {
  const { inst, log } = loadHome({ school: null, navMode: 'ok' })
  inst.onShow()
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 1, '导航完成前第二次 onShow 被挡住（守卫有效）')
  inst.goSchool()
  assert.strictEqual(log.navigateTo.length, 1, '导航完成前点校名也被挡住（共用守卫）')
  log.flushNav()             // 真机：complete 异步到达
  inst.goSchool()
  assert.strictEqual(log.navigateTo.length, 2, 'complete 之后入口恢复')
})

test('守卫的真实保护窗口 = 直到 complete 回来为止（同步 complete 下窗口≈0，第二次 onShow 仍会再压一层）', () => {
  const { inst, log } = loadHome({ school: null, navMode: 'sync' })
  inst.onShow()
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 2, '⚠️ 保护窗口只在 complete 之前；真机上若 onShow 晚于 complete 仍会重复压栈')
})

console.log('\n[B] navigateTo 失败（页面栈满）')

test('fail + complete → 标志位复位，可重试', () => {
  const { inst, log } = loadHome({ school: null, navMode: 'fail' })
  inst.onShow()
  assert.strictEqual(inst._pushingSchool, false, 'fail 后必须复位，否则入口锁死')
  inst.onShow()
  assert.strictEqual(log.navigateTo.length, 2, '失败后下一次 onShow 仍会重试')
})

// 原用例断言「fail 后 loading=true，停在无限骨架」（= 修复前的现状，QA 记为 P2-b）；
// P2-b 修复后语义反转：fail 必须落错误态，让现成的「重新加载」按钮能自救。
test('fail 后落可自救的错误态：清场 + loading=false + error=true（P2-b 修复）', () => {
  const { inst, log } = loadHome({
    school: null,
    navMode: 'fail',
    products: [{ id: 1, title: '北大旧商品' }]
  })
  Object.assign(inst.data, {
    schoolName: '北京大学',
    products: [{ id: 1, title: '北大旧商品' }],
    onSaleCount: 12,
    countText: '本校在售 12',
    loading: false
  })
  inst.onShow()
  assert.strictEqual(inst.data.schoolName, '')
  assert.deepStrictEqual(inst.data.products, [], 'P2-1 修复在失败路径下同样生效')
  assert.strictEqual(inst.data.countText, '本校在售')
  assert.strictEqual(inst.data.loading, false, '跳转失败必须退出骨架态')
  assert.strictEqual(inst.data.error, true, '必须落错误态，否则用户只能看无限转圈、无重试入口')
  log.flushTimers()
})

test('已有学校时点校名切校失败 → 不改动已渲染内容（guiding=false 不落错误态）', () => {
  const { inst, log } = loadHome({ school: { id: 3, name: '北京大学' }, navMode: 'fail' })
  Object.assign(inst.data, {
    schoolName: '北京大学',
    products: [{ id: 1, title: '北大在售商品' }],
    loading: false,
    error: false,
    countText: '本校在售 5'
  })
  inst.goSchool()
  assert.strictEqual(log.navigateTo.length, 1)
  assert.strictEqual(inst.data.error, false, '切校失败不能把已有内容切成错误页')
  assert.strictEqual(inst.data.loading, false)
  assert.deepStrictEqual(inst.data.products, [{ id: 1, title: '北大在售商品' }])
  assert.strictEqual(inst.data.schoolName, '北京大学')
  log.flushTimers()
})

console.log('\n---------------------------------------------')
console.log(`通过 ${pass} · 失败 ${failures.length}`)
if (failures.length) {
  failures.forEach(f => console.log('  ✗ ' + f.name + ' :: ' + f.msg))
  process.exit(1)
}
