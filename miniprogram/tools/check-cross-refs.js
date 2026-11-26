#!/usr/bin/env node
/**
 * 跨文件符号引用检查（js → js）。
 *
 * 为什么需要它：`selfcheck.py` 只查 wxml→js 的事件绑定。2026-10-27 的提交事故里
 * 有两类它完全看不见、但一跑就崩的错：
 *   1) `pages/home/index.js` 调 `this.getTabBar().syncUnread()`，而提交树里的
 *      `custom-tab-bar/index.js` 没有这个方法 → 首页 onShow 直接 TypeError；
 *   2) `pages/order-confirm/index.js` 调 `fmt.money2()`，而提交树里的
 *      `utils/fmt.js` 只导出 `{ money, maskPhone, timeHuman, remainHuman }` → 下单页崩。
 * 根因都是「只提交了半个批次」：JS 提了、它依赖的工具/组件没提。
 *
 * 检查三类引用：
 *   - `fmt.<name>(`      → utils/fmt.js 的 module.exports
 *   - `route.<name>`     → utils/order-route.js 的 module.exports
 *   - `getTabBar().<name>(` → custom-tab-bar/index.js 的方法定义
 *
 * 用法（在 miniprogram/ 下）：node tools/check-cross-refs.js
 */
const fs = require('fs')
const path = require('path')

const ROOT = process.cwd()   // 约定在 miniprogram/ 下执行
const errors = []

function rel(p) { return path.relative(ROOT, p) }

/** 解析 `module.exports = { a, b, c }` 里的符号名（支持跨行） */
function exportedNames(file) {
  const src = fs.readFileSync(file, 'utf8')
  const m = src.match(/module\.exports\s*=\s*\{([\s\S]*?)\}/)
  if (!m) return new Set()
  return new Set(m[1].split(',').map(s => s.trim().split(':')[0].trim()).filter(Boolean))
}

function walk(dir, out) {
  for (const name of fs.readdirSync(dir)) {
    if (['node_modules', '.git', 'miniapp', 'dist', 'coverage', 'assets'].includes(name)) continue
    const p = path.join(dir, name)
    const st = fs.statSync(p)
    if (st.isDirectory()) walk(p, out)
    else if (name.endsWith('.js')) out.push(p)
  }
  return out
}

const fmtFile = path.join(ROOT, 'utils', 'fmt.js')
const routeFile = path.join(ROOT, 'utils', 'order-route.js')
const tabBarFile = path.join(ROOT, 'custom-tab-bar', 'index.js')

const fmtExports = fs.existsSync(fmtFile) ? exportedNames(fmtFile) : new Set()
const routeExports = fs.existsSync(routeFile) ? exportedNames(routeFile) : new Set()
const tabBarSrc = fs.existsSync(tabBarFile) ? fs.readFileSync(tabBarFile, 'utf8') : ''

const files = walk(ROOT, [])
let checked = 0

for (const file of files) {
  // 检查器自身与测试桩不参与（它们可以故意引用不存在的符号）
  if (file.includes(`${path.sep}tools${path.sep}`)) continue
  const src = fs.readFileSync(file, 'utf8')
  const where = rel(file)

  // 1) fmt.xxx(
  for (const m of src.matchAll(/\bfmt\.([A-Za-z_]\w*)\s*\(/g)) {
    const name = m[1]
    checked++
    if (!fmtExports.has(name)) {
      errors.push(`${where}: 调用了 fmt.${name}()，但 utils/fmt.js 未导出（当前导出: ${[...fmtExports].join(', ') || '无'}）`)
    }
  }

  // 2) route.xxx（属性访问，如 route.ROUTES.product）
  for (const m of src.matchAll(/\broute\.([A-Za-z_]\w*)/g)) {
    const name = m[1]
    checked++
    if (!routeExports.has(name)) {
      errors.push(`${where}: 引用了 route.${name}，但 utils/order-route.js 未导出（当前导出: ${[...routeExports].join(', ') || '无'}）`)
    }
  }

  // 3) this.getTabBar().xxx(
  for (const m of src.matchAll(/getTabBar\(\)\s*(?:&&[^.]*)?\.\s*([A-Za-z_]\w*)\s*\(/g)) {
    const name = m[1]
    if (name === 'setData') continue
    checked++
    if (!tabBarSrc) {
      errors.push(`${where}: 调用 getTabBar().${name}()，但 custom-tab-bar/index.js 不存在`)
    } else if (!new RegExp(`\\b${name}\\s*\\(`).test(tabBarSrc)) {
      errors.push(`${where}: 调用 getTabBar().${name}()，但 custom-tab-bar/index.js 里没有该方法（首页 onShow 会 TypeError）`)
    }
  }
}

console.log(`跨文件引用检查：扫描 ${files.length} 个 js，校验引用 ${checked} 处，错误 ${errors.length}`)
for (const e of errors) console.log('  ✗ ' + e)
process.exit(errors.length ? 1 : 0)
