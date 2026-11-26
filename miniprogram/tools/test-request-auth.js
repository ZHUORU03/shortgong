#!/usr/bin/env node
/**
 * QA 回归用例：登录门 `requireLogin` / 真登录标记自愈（utils/request.js）。
 *
 * 为什么单独一套：2026-10-27 并发改动给 requireLogin 加了 `healExplicitFlag()`
 * 自愈分支（request.js:210-217），这是「选校后下单 / 发布 / 收藏」的前置门，
 * 但选校三套桩都没走到它 —— 不覆盖就等于没回归。
 *
 * 每例都清空 require 缓存重载模块，避免 `_phoneChecked` / `_loginPromise` 跨例串味。
 *
 * 用法：node tools/test-request-auth.js
 */
const path = require('path')
const assert = require('assert')

const REQUEST_PATH = path.join(__dirname, '..', 'utils', 'request.js')
const APP_PATH = path.join(__dirname, '..', 'app.js')
const LOGGED_FLAG = 'mk_logged_explicit'
const PHONE_FLAG = 'mk_phone_checked'

/**
 * @param {{token?:string, loggedFlag?:boolean, hasPhone?:boolean|null, meThrows?:boolean}} opts
 *        hasPhone=null 表示 /user/me 抛错
 */
function load(opts) {
  const storage = {}
  if (opts.token) storage.mk_token = opts.token
  if (opts.loggedFlag) storage[LOGGED_FLAG] = '1'
  const log = { navigateTo: [], requests: [], toasts: [] }

  global.wx = {
    getStorageSync: k => (k in storage ? storage[k] : ''),
    setStorageSync: (k, v) => { storage[k] = v },
    removeStorageSync: k => { delete storage[k] },
    navigateTo: o => { log.navigateTo.push(o.url) },
    switchTab: () => {},
    login: o => o.success({ code: 'CODE' }),
    request: o => {
      log.requests.push(o.url)
      if (/\/user\/me/.test(o.url)) {
        if (opts.meThrows || opts.hasPhone === null) {
          return o.success({ statusCode: 200, data: { code: 1002, msg: '登录已过期' } })
        }
        return o.success({ statusCode: 200, data: { code: 0, data: { hasPhone: !!opts.hasPhone } } })
      }
      o.success({ statusCode: 200, data: { code: 0, data: {} } })
    }
  }

  let appCfg = null
  global.App = cfg => { appCfg = cfg }
  global.getApp = () => appCfg
  delete require.cache[require.resolve(APP_PATH)]
  require(APP_PATH)
  appCfg.onLaunch.call(appCfg)
  appCfg.globalData.token = opts.token || ''

  delete require.cache[require.resolve(REQUEST_PATH)]
  const mod = require(REQUEST_PATH)
  return { mod, app: appCfg, storage, log }
}

let pass = 0
const failures = []
const queue = []
function test(name, fn) { queue.push({ name, fn }) }
function group(title) { queue.push({ name: title, header: true }) }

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
group('[A] 无 token：直接拦')

test('无 token → 返回 false、跳登录页、__afterLogin 被记录', async () => {
  const { mod, app, log } = load({})
  const ok = await mod.requireLogin('submit-order')
  assert.strictEqual(ok, false)
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
  assert.strictEqual(app.globalData.__afterLogin, 'submit-order')
  assert.deepStrictEqual(log.requests, [], '不该白打接口')
})

test('无 token 且不传 afterLogin → 不写 __afterLogin、仍跳登录', async () => {
  const { mod, app, log } = load({})
  assert.strictEqual(await mod.requireLogin(null), false)
  assert.strictEqual(app.globalData.__afterLogin, null)
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
})

// ----------------------------------------------------------------
group('[B] 有 token 但「真登录」标记丢失 → healExplicitFlag 自愈分支')

test('标记丢失 + 已绑手机号 → 自愈成功：补回标记，放行，不跳登录', async () => {
  const { mod, app, storage, log } = load({ token: 'tk', loggedFlag: false, hasPhone: true })
  const ok = await mod.requireLogin('buy')
  assert.strictEqual(ok, true, '已绑号的人必然走过登录页，应自愈放行')
  assert.strictEqual(storage[LOGGED_FLAG], '1', '必须补回 mk_logged_explicit')
  assert.strictEqual(mod.isExplicitLogged(), true)
  assert.deepStrictEqual(log.navigateTo, [], '不该跳登录页')
  assert.ok(log.requests.filter(u => /\/user\/me/.test(u)).length >= 1)
  assert.strictEqual(app.globalData.__afterLogin, null, '放行时不该残留待执行动作')
})

test('标记丢失 + 未绑手机号（孤儿 token）→ 自愈失败：按游客拦到登录页', async () => {
  const { mod, storage, log } = load({ token: 'tk', loggedFlag: false, hasPhone: false })
  const ok = await mod.requireLogin('buy')
  assert.strictEqual(ok, false, 'v1.3 口径：没主动登录过不许写操作')
  assert.ok(!storage[LOGGED_FLAG], '不许误补标记')
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
})

test('标记丢失 + /user/me 报错（token 失效）→ 自愈失败、不补标记、拦到登录页', async () => {
  const { mod, storage, log } = load({ token: 'tk', loggedFlag: false, hasPhone: null })
  assert.strictEqual(await mod.requireLogin('buy'), false)
  assert.ok(!storage[LOGGED_FLAG], '接口失败不许误补标记（否则伪登录复活）')
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
})

// ----------------------------------------------------------------
group('[C] 标记齐全：手机号核实 + 缓存')

test('标记齐全 + 已绑号 → 放行', async () => {
  const { mod, log } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  assert.strictEqual(await mod.requireLogin('buy'), true)
  assert.deepStrictEqual(log.navigateTo, [])
})

test('标记齐全 + 未绑号 → 拦到登录页补授权（后端 1108 同口径）', async () => {
  const { mod, log } = load({ token: 'tk', loggedFlag: true, hasPhone: false })
  assert.strictEqual(await mod.requireLogin('buy'), false)
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
})

test('/user/me 只打一次：_phoneChecked 内存缓存生效', async () => {
  const { mod, log } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  await mod.requireLogin('buy')
  await mod.requireLogin('buy')
  await mod.requireLogin('buy')
  const meCalls = log.requests.filter(u => /\/user\/me/.test(u)).length
  assert.strictEqual(meCalls, 1, '重复调用不应重复核实手机号，实际 ' + meCalls + ' 次')
})

test('核实结果落盘 PHONE_FLAG', async () => {
  const { mod, storage } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  await mod.requireLogin('buy')
  assert.strictEqual(storage[PHONE_FLAG], '1')
})

// ----------------------------------------------------------------
group('[D] clearAuth / resetPhoneCheck 与 requireLogin 的联动（退出登录、换账号）')

test('clearAuth → token / 标记 / 手机号缓存全清，globalData.token 置空', async () => {
  const { mod, app, storage } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  await mod.requireLogin('buy')          // 先让 _phoneChecked / PHONE_FLAG 有值
  mod.clearAuth()
  assert.strictEqual(app.globalData.token, '')
  assert.strictEqual(app.globalData.userInfo, null)
  assert.ok(!storage.mk_token, 'mk_token 必须删')
  assert.ok(!storage[LOGGED_FLAG], '标记必须删（否则伪登录复活）')
  assert.ok(!storage[PHONE_FLAG], '手机号核实缓存必须删')
})

test('退出登录后再 requireLogin → 重新按游客拦截（不会放行）', async () => {
  const { mod, log } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  assert.strictEqual(await mod.requireLogin('buy'), true)
  mod.clearAuth()
  log.navigateTo.length = 0
  assert.strictEqual(await mod.requireLogin('buy'), false, '清态后必须回到未登录口径')
  assert.deepStrictEqual(log.navigateTo, ['/pages/login/index'])
})

test('resetPhoneCheck → 下次 requireLogin 重新核实（换账号后手机号状态不复用）', async () => {
  const { mod, log } = load({ token: 'tk', loggedFlag: true, hasPhone: true })
  await mod.requireLogin('buy')
  mod.resetPhoneCheck()
  await mod.requireLogin('buy')
  assert.strictEqual(log.requests.filter(u => /\/user\/me/.test(u)).length, 2, 'reset 后必须重新核实')
})

// ----------------------------------------------------------------
group('[E] 导出契约（本次并发改动新增两个符号，漏导出即运行时 TypeError）')

test('AUTH_STORAGE_KEYS 已导出且包含四个登录态键', () => {
  const { mod } = load({})
  assert.ok(Array.isArray(mod.AUTH_STORAGE_KEYS), 'settings.onClearCache 会 forEach 它')
  assert.deepStrictEqual(mod.AUTH_STORAGE_KEYS.slice().sort(),
    ['mk_logged_explicit', 'mk_phone_checked', 'mk_school', 'mk_token'])
})

test('healExplicitFlag 已导出且可直接调用（profile 页依赖）', async () => {
  const { mod } = load({ token: 'tk', hasPhone: true })
  assert.strictEqual(typeof mod.healExplicitFlag, 'function')
  assert.strictEqual(await mod.healExplicitFlag(), true)
})

test('全站 require 到的符号都在导出清单里（防漏导出白屏）', () => {
  const { mod } = load({})
  const imported = ['api', 'anon', 'doLogin', 'explicitLogin', 'ensureAuth', 'requireLogin',
    'consumeAfterLogin', 'upload', 'isExplicitLogged', 'clearAuth', 'markLogged',
    'resetPhoneCheck', 'healExplicitFlag', 'imgUrl', 'AUTH_STORAGE_KEYS']
  const missing = imported.filter(k => mod[k] === undefined)
  assert.deepStrictEqual(missing, [], '以下符号被 require 但没导出: ' + missing.join(','))
})

runAll()
