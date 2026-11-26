#!/usr/bin/env node
/**
 * QA 回归用例：选校页选校链路（pages/school-select/index.js onPick / doPick）。
 *
 * app.setSchool 用**真实的** app.js 实现，只桩掉平台 API，验证
 * 「协议未勾 → 弹层」「dataset 缺失 → 不写脏」「游客 → 只写本地」「登录 → A05 校名取 d.school.name」。
 *
 * 用法：node tools/test-school-select.js
 */
const path = require('path')
const assert = require('assert')

const APP_PATH = path.join(__dirname, '..', 'app.js')
const PAGE_PATH = path.join(__dirname, '..', 'pages', 'school-select', 'index.js')
const REQUEST_PATH = path.join(__dirname, '..', 'utils', 'request.js')

let pass = 0
const failures = []
const queue = []
function test(name, fn) { queue.push({ name, fn }) }
function group(title) { queue.push({ name: title, header: true }) }

/**
 * @param {{token?:string, storage?:object, putResponse?:any, putError?:any, schoolsResponse?:object}} opts
 */
function load(opts) {
  const storage = Object.assign({}, opts.storage || {})
  const log = { navigateTo: [], switchTab: [], navigateBack: 0, toasts: [], modals: [], requests: [] }
  const pending = []

  global.wx = {
    getStorageSync: k => (k in storage ? storage[k] : ''),
    setStorageSync: (k, v) => { storage[k] = v },
    removeStorageSync: k => { delete storage[k] },
    navigateTo: o => { log.navigateTo.push(o.url) },
    switchTab: o => { log.switchTab.push(o.url) },
    navigateBack: () => { log.navigateBack++ },
    showToast: o => { log.toasts.push(o.title) },
    showModal: o => { log.modals.push({ title: o.title, content: o.content }); o.success && o.success({ confirm: true, cancel: false }) },
    login: o => o.success({ code: 'CODE' }),
    request: o => {
      log.requests.push(o.url)
      const body = { code: 0, data: {} }
      if (/\/auth\/login/.test(o.url)) body.data = { token: 'new-token', user: { id: 1, schoolId: null, schoolName: null }, needSchool: true }
      if (/\/user\/school/.test(o.url)) {
        if (opts.putError) return o.success({ statusCode: 200, data: { code: opts.putError.code, msg: opts.putError.message } })
        body.data = opts.putResponse || {}
      }
      if (/\/schools\/\d+$/.test(o.url)) body.data = { id: 1, onSaleCount: 3 }
      if (/\/schools/.test(o.url)) body.data = Object.assign({ groups: [], hot: [], total: 0 }, opts.schoolsResponse || {})
      o.success({ statusCode: 200, data: body })
    }
  }

  // 真实 app 实例（含真实 setSchool / setToken）
  let appCfg = null
  global.App = cfg => { appCfg = cfg }
  global.getApp = () => appCfg
  delete require.cache[require.resolve(APP_PATH)]
  require(APP_PATH)
  appCfg.onLaunch.call(appCfg)
  appCfg.globalData.token = opts.token || ''

  let pageCfg = null
  global.Page = cfg => { pageCfg = cfg }
  global.getCurrentPages = () => [{ route: 'pages/home/index' }, { route: 'pages/school-select/index' }]
  delete require.cache[require.resolve(REQUEST_PATH)]
  delete require.cache[require.resolve(PAGE_PATH)]
  require(PAGE_PATH)

  const inst = Object.create(pageCfg)
  inst.data = JSON.parse(JSON.stringify(pageCfg.data))
  inst.setData = function (patch) {
    Object.keys(patch).forEach(k => {
      if (k.indexOf('.') > 0) {
        const [a, b] = k.split('.')
        inst.data[a] = Object.assign({}, inst.data[a], { [b]: patch[k] })
      } else inst.data[k] = patch[k]
    })
  }
  inst._groupLimit = {}
  // setTimeout 立即执行，便于断言 600ms 后的跳转目标
  const realSetTimeout = global.setTimeout
  global.setTimeout = fn => { pending.push(fn); return 0 }
  inst.flush = () => { pending.splice(0).forEach(fn => fn()); global.setTimeout = realSetTimeout }
  return { inst, app: appCfg, log, storage, flushTimers: () => { pending.splice(0).forEach(fn => fn()) } }
}

const tick = () => new Promise(r => process.nextTick(r))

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
group('[A] onPick 入口守卫')

test('未勾协议 → 弹 wx.showModal（不是一闪而过的 toast），且不写学校', () => {
  const { inst, app, log } = load({})
  inst.data.agreed = false
  inst.onPick({ currentTarget: { dataset: { id: 3, name: '北京大学' } } })
  assert.strictEqual(log.modals.length, 1, '应弹 modal')
  assert.strictEqual(log.toasts.length, 0, '不应只用 toast')
  assert.strictEqual(app.globalData.school, null)
})

test('已勾协议 + dataset 缺 name → toast 且不写脏学校', () => {
  const { inst, app, log } = load({})
  inst.data.agreed = true
  inst.onPick({ currentTarget: { dataset: { id: 3 } } })
  assert.ok(log.toasts.length === 1)
  assert.strictEqual(app.globalData.school, null, '不许写入 {id:3, name:undefined}')
})

test('已勾协议 + dataset 全缺（渲染异常）→ toast 且不发 A05 请求', () => {
  const { inst, app, log } = load({ token: 'tk' })
  inst.data.agreed = true
  inst.data.isGuest = false
  inst.onPick({ currentTarget: { dataset: {} } })
  assert.ok(log.toasts.length === 1)
  assert.deepStrictEqual(log.requests.filter(u => /user\/school/.test(u)), [])
})

// ----------------------------------------------------------------
group('[B] 游客选校（纯本地）')

test('游客选校成功 → 落盘 + toast 带校名 + switchTab 回首页', async () => {
  const { inst, app, log, storage, flushTimers } = load({ storage: {} })
  inst.data.agreed = true
  inst.data.isGuest = true
  inst.data.from = ''
  inst.onPick({ currentTarget: { dataset: { id: 3, name: '北京大学' } } })
  await tick()
  assert.deepStrictEqual(app.globalData.school, { id: 3, name: '北京大学' })
  assert.deepStrictEqual(storage.mk_school, { id: 3, name: '北京大学' })
  assert.ok(log.toasts.some(t => /已选择 北京大学/.test(t)))
  assert.deepStrictEqual(log.requests.filter(u => /user\/school/.test(u)), [], '游客不应调 A05')
  flushTimers()
  assert.deepStrictEqual(log.switchTab, ['/pages/home/index'])
})

test('游客从「我的」进（from=profile）→ navigateBack 而不是 switchTab', async () => {
  const { inst, log, flushTimers } = load({})
  inst.data.agreed = true
  inst.data.isGuest = true
  inst.data.from = 'profile'
  inst.onPick({ currentTarget: { dataset: { id: 3, name: '北京大学' } } })
  await tick()
  flushTimers()
  assert.strictEqual(log.navigateBack, 1)
  assert.deepStrictEqual(log.switchTab, [])
})

test('游客选校 name 全空格 → setSchool 拒绝 → 提示失败且不跳转（不会静默成功）', async () => {
  const { inst, app, log, flushTimers } = load({})
  inst.data.agreed = true
  inst.data.isGuest = true
  inst.onPick({ currentTarget: { dataset: { id: 3, name: '   ' } } })
  await tick()
  flushTimers()
  assert.strictEqual(app.globalData.school, null, '全空格校名必须被拒')
  assert.ok(log.toasts.some(t => /选择失败/.test(t)))
  assert.deepStrictEqual(log.switchTab, [], '写失败不许跳转（避免回首页又弹回来）')
})

// ----------------------------------------------------------------
group('[C] 登录态选校（A05）')

test('A05 返回 school{id,name} → 校名取 d.school.name，token 替换', async () => {
  const { inst, app, log, flushTimers } = load({
    token: 'old-token',
    putResponse: { token: 'brand-new-token', school: { id: 7, name: '清华大学', shortName: '清华' }, hasActiveOrder: false }
  })
  inst.data.agreed = true
  inst.data.isGuest = false
  inst.onPick({ currentTarget: { dataset: { id: 7, name: '清华（列表名）' } } })
  await tick(); await tick()
  assert.deepStrictEqual(app.globalData.school, { id: 7, name: '清华大学' })
  assert.strictEqual(app.globalData.token, 'brand-new-token')
  assert.ok(log.toasts.some(t => /已选择 清华大学/.test(t)))
  flushTimers()
  assert.deepStrictEqual(log.switchTab, ['/pages/home/index'])
})

test('A05 未返回 school（后端降级）→ 回落列表项 name，仍能写入', async () => {
  const { inst, app } = load({ token: 'tk', putResponse: { token: 't2', hasActiveOrder: false } })
  inst.data.agreed = true
  inst.data.isGuest = false
  inst.onPick({ currentTarget: { dataset: { id: 9, name: '复旦（列表名）' } } })
  await tick(); await tick()
  assert.deepStrictEqual(app.globalData.school, { id: 9, name: '复旦（列表名）' })
})

test('A05 报错 → toast 错误文案，不写学校', async () => {
  const { inst, app, log } = load({ token: 'tk', putError: { code: 1103, message: '该学校暂不可选' } })
  inst.data.agreed = true
  inst.data.isGuest = false
  inst.onPick({ currentTarget: { dataset: { id: 9, name: '某大学' } } })
  await tick(); await tick()
  assert.strictEqual(app.globalData.school, null)
  assert.ok(log.toasts.some(t => /暂不可选/.test(t)))
})

// ----------------------------------------------------------------
group('[D] onLoad 提前返回条件')

test('已有完整缓存 + 非 from 进入 → switchTab 回首页（不重复加载）', () => {
  const { inst, log } = load({ storage: { mk_school: { id: 3, name: '北京大学' } } })
  inst.onLoad({})
  assert.deepStrictEqual(log.switchTab, ['/pages/home/index'])
})

test('半截缓存 {id:3} → onLaunch 已清 → 留在本页加载列表', () => {
  const { inst, log } = load({ storage: { mk_school: { id: 3 } } })
  inst.onLoad({})
  assert.deepStrictEqual(log.switchTab, [], '半截缓存不该被当成已选校')
  assert.ok(log.requests.some(u => /\/schools/.test(u)), '应加载学校列表让用户重选')
})

test('from=profile（主动切校）→ 即使有完整缓存也留在本页', () => {
  const { inst, log } = load({ storage: { mk_school: { id: 3, name: '北京大学' } } })
  inst.onLoad({ from: 'profile' })
  assert.deepStrictEqual(log.switchTab, [])
  assert.ok(log.requests.some(u => /\/schools/.test(u)))
})

// ----------------------------------------------------------------
group('[E] load() 回写 hasActiveOrder（P3-1）')

test('接口返回 hasActiveOrder=true → 回写到 data（FR-105 切校提示依赖它）', async () => {
  const { inst } = load({ schoolsResponse: { hasActiveOrder: true } })
  inst.load('')
  await tick()
  assert.strictEqual(inst.data.hasActiveOrder, true, 'v1.2 重写时漏回写，导致 FR-105 弹层恒不触发')
})

test('接口未返回 hasActiveOrder（匿名 / 后端当前契约）→ false，不误报', async () => {
  const { inst } = load({})
  inst.load('')
  await tick()
  assert.strictEqual(inst.data.hasActiveOrder, false)
})

runAll()
