#!/usr/bin/env node
/**
 * QA 回归用例：学校状态机（app.js 的 normalizeSchool / onLaunch / setSchool）。
 *
 * 小程序页面逻辑不能直接跑在 Node 里（依赖 wx / App / Page 全局），这里用最小
 * 桩件加载真实 app.js，只替换平台 API，**不改被测代码**。
 *
 * 用法：node tools/test-school-state.js
 */
const path = require('path')
const assert = require('assert')

const APP_PATH = path.join(__dirname, '..', 'app.js')
const KEY = 'mk_school'

/** 每个用例都重新加载一份干净的 app.js，避免模块级状态串味 */
function loadApp(initialStorage) {
  const storage = Object.assign({}, initialStorage || {})
  const calls = { set: [], remove: [], clear: 0 }
  global.wx = {
    getStorageSync: k => (k in storage ? storage[k] : ''),
    setStorageSync: (k, v) => { storage[k] = v; calls.set.push([k, v]) },
    removeStorageSync: k => { delete storage[k]; calls.remove.push(k) },
    clearStorageSync: () => { Object.keys(storage).forEach(k => delete storage[k]); calls.clear++ }
  }
  let captured = null
  global.App = cfg => { captured = cfg }
  global.getApp = () => captured
  delete require.cache[require.resolve(APP_PATH)]
  require(APP_PATH)
  assert.ok(captured, 'app.js 没有调用 App()')
  // 用「实例」跑 onLaunch / setSchool，把 this 指到 captured
  captured.onLaunch.call(captured)
  return { app: captured, storage, calls }
}

let pass = 0
const failures = []
function test(name, fn) {
  try {
    fn()
    pass++
    console.log('  ✓ ' + name)
  } catch (e) {
    failures.push({ name, msg: e.message })
    console.log('  ✗ ' + name + '\n      ' + e.message)
  }
}

// ---------------------------------------------------------------- onLaunch 恢复
console.log('\n[A] onLaunch 恢复学校缓存')

test('脏缓存 {id:3}（无 name）→ 清缓存、school 视为 null', () => {
  const { app, storage, calls } = loadApp({ [KEY]: { id: 3 } })
  assert.strictEqual(app.globalData.school, null)
  assert.ok(!(KEY in storage), 'mk_school 应被删除')
  assert.deepStrictEqual(calls.remove, [KEY])
})

test('脏缓存空对象 {} → 清缓存、school 视为 null', () => {
  const { app, storage } = loadApp({ [KEY]: {} })
  assert.strictEqual(app.globalData.school, null)
  assert.ok(!(KEY in storage))
})

test('脏缓存字符串 "3" / 数字 3 → 视为未选校', () => {
  assert.strictEqual(loadApp({ [KEY]: '3' }).app.globalData.school, null)
  assert.strictEqual(loadApp({ [KEY]: 3 }).app.globalData.school, null)
})

test('好缓存 {id:3,name:"北京大学"} → 原样恢复', () => {
  const { app } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  assert.deepStrictEqual(app.globalData.school, { id: 3, name: '北京大学' })
})

test('好缓存 but name 带空格 → 恢复时 trim', () => {
  const { app } = loadApp({ [KEY]: { id: 3, name: '  北京大学  ' } })
  assert.deepStrictEqual(app.globalData.school, { id: 3, name: '北京大学' })
})

test('无缓存 → school = null，且不产生 removeStorageSync 调用之外的行为', () => {
  const { app, calls } = loadApp({})
  assert.strictEqual(app.globalData.school, null)
  assert.deepStrictEqual(calls.set, [], '无缓存不应写盘')
})

// ---------------------------------------------------------------- setSchool 写入
console.log('\n[B] setSchool 写入校验')

test('正常写入 → 返回生效对象 + 落盘', () => {
  const { app, storage } = loadApp({})
  const saved = app.setSchool({ id: 3, name: '北京大学' })
  assert.deepStrictEqual(saved, { id: 3, name: '北京大学' })
  assert.deepStrictEqual(app.globalData.school, saved)
  assert.deepStrictEqual(storage[KEY], saved)
})

test('脏写入 {id:3, name:undefined} → 整次忽略，保留旧校', () => {
  const { app, storage } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  const saved = app.setSchool({ id: 9, name: undefined })
  assert.deepStrictEqual(saved, { id: 3, name: '北京大学' })
  assert.deepStrictEqual(app.globalData.school, { id: 3, name: '北京大学' })
  assert.deepStrictEqual(storage[KEY], { id: 3, name: '北京大学' })
})

test('脏写入 {} / undefined.name → 旧校为 null 时返回 null，不落盘', () => {
  const { app, storage, calls } = loadApp({})
  assert.strictEqual(app.setSchool({}), null)
  assert.strictEqual(app.setSchool({ id: 3 }), null)
  assert.strictEqual(app.setSchool({ name: '北京大学' }), null)
  assert.strictEqual(app.globalData.school, null)
  assert.deepStrictEqual(calls.set, [])
  assert.ok(!(KEY in storage))
})

test('setSchool(null) → 显式清空 + 删缓存', () => {
  const { app, storage, calls } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  assert.strictEqual(app.setSchool(null), null)
  assert.strictEqual(app.globalData.school, null)
  assert.ok(!(KEY in storage))
  assert.deepStrictEqual(calls.remove, [KEY])
})

// P3-4 修复后语义反转：只有**显式 null** 才是清空；undefined 属「无效写入」，
// 必须保留旧校（否则 setSchool(maybeUndefined) 会静默把已有学校抹掉）
test('setSchool(undefined) → 无效写入，保留旧校（不清内存、不清缓存）', () => {
  const { app, storage, calls } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  assert.deepStrictEqual(app.setSchool(undefined), { id: 3, name: '北京大学' })
  assert.deepStrictEqual(app.globalData.school, { id: 3, name: '北京大学' })
  assert.deepStrictEqual(storage[KEY], { id: 3, name: '北京大学' })
  assert.deepStrictEqual(calls.remove, [], '不该动 mk_school')
})

test('setSchool(undefined) 且当前无校 → 返回 null，且不落盘不报错', () => {
  const { app, storage, calls } = loadApp({})
  assert.strictEqual(app.setSchool(undefined), null)
  assert.strictEqual(app.globalData.school, null)
  assert.deepStrictEqual(calls.set, [])
  assert.ok(!(KEY in storage))
})

test('边界：id 为字符串 "3" + name 带空格 → 接受并 trim', () => {
  const { app, storage } = loadApp({})
  const saved = app.setSchool({ id: '3', name: '  北京大学  ' })
  assert.deepStrictEqual(saved, { id: '3', name: '北京大学' })
  assert.deepStrictEqual(storage[KEY], saved)
})

test('边界：id = 0 → 当前实现接受（0 不是空值）', () => {
  const { app } = loadApp({})
  const saved = app.setSchool({ id: 0, name: '零号大学' })
  assert.deepStrictEqual(saved, { id: 0, name: '零号大学' })
  // ⚠️ 但首页判 picked 用 `school.id` 真值，id=0 会被判「未选校」→ 记录为风险，不是断言失败
  assert.strictEqual(!!(saved && saved.id && saved.name), false, '首页 picked 判定对 id=0 为 false')
})

test('幂等：同校重复写入不重复落盘', () => {
  const { app, calls } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  app.setSchool({ id: 3, name: '北京大学' })
  assert.deepStrictEqual(calls.set, [], '同校不应再次写盘')
})

test('幂等：id 数字/字符串混用视为同校', () => {
  const { app, calls } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  app.setSchool({ id: '3', name: '北京大学' })
  assert.deepStrictEqual(calls.set, [])
})

test('换校：写新校并覆盖落盘', () => {
  const { app, storage } = loadApp({ [KEY]: { id: 3, name: '北京大学' } })
  const saved = app.setSchool({ id: 7, name: '清华大学' })
  assert.deepStrictEqual(saved, { id: 7, name: '清华大学' })
  assert.deepStrictEqual(storage[KEY], { id: 7, name: '清华大学' })
})

// ---------------------------------------------------------------- 首页 picked 判定
console.log('\n[C] 首页 picked 判定与 app.js 归一化保持一致')

function picked(school) {
  return !!(school && school.id && school.name)
}

test('脏缓存经 onLaunch 后 picked 恒为 false（首页必然回落选校页）', () => {
  const { app } = loadApp({ [KEY]: { id: 3 } })
  assert.strictEqual(picked(app.globalData.school), false)
})

test('任何 setSchool 成功写入后 picked 恒为 true（不会出现「有 school 但 picked false」）', () => {
  const seeds = [
    { id: 1, name: 'A' }, { id: '1', name: 'A' }, { id: 1, name: ' A ' }, { id: 'x', name: 'X大学' }
  ]
  seeds.forEach(seed => {
    const { app } = loadApp({})
    const saved = app.setSchool(seed)
    assert.strictEqual(picked(app.globalData.school), true, '写入后 picked 应为 true: ' + JSON.stringify(seed))
    assert.strictEqual(picked(saved), true)
  })
})

test('唯一的 picked=false 例外：id=0（后端自增主键不会为 0，风险记录用）', () => {
  const { app } = loadApp({})
  app.setSchool({ id: 0, name: '零号大学' })
  assert.strictEqual(picked(app.globalData.school), false)
})

// ---------------------------------------------------------------- 结果
console.log('\n---------------------------------------------')
console.log(`通过 ${pass} · 失败 ${failures.length}`)
if (failures.length) {
  failures.forEach(f => console.log('  ✗ ' + f.name + ' :: ' + f.msg))
  process.exit(1)
}
