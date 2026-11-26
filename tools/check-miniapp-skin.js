#!/usr/bin/env node
const fs = require('node:fs')
const path = require('node:path')
const { parseArgs } = require('node:util')

const root = path.resolve(__dirname, '..')
const miniapp = path.join(root, 'miniprogram')
const themeDirectory = path.join(root, 'design/xiaoduangong/themes')
const errors = []
const validPath = /^(?:[\w-]+\/)*[\w.-]+$/
const validAsset = /^[\w-]+\.(?:webp|png|jpg|jpeg)$/
const error = message => errors.push(message)
const read = filename => fs.readFileSync(filename, 'utf8')
const json = filename => JSON.parse(read(filename))
const file = (base, relative) => typeof relative === 'string' && validPath.test(relative) &&
  relative !== '.' && relative !== '..' && fs.statSync(path.join(base, relative), { throwIfNoEntry: false })?.isFile()

function requireFile(base, relative, context) {
  if (file(base, relative)) return true
  error(`${context}缺少文件 ${relative}`)
  return false
}

function sameList(actual, expected, context) {
  if (JSON.stringify(actual) !== JSON.stringify(expected)) {
    error(`${context}不一致（实际 ${actual.join(', ') || '无'}，清单 ${expected.join(', ') || '无'}）`)
  }
}

function references(source, directory) {
  const paths = [...source.matchAll(/\/(assets\/[\w-]+\/[\w-]+\.(?:webp|png|jpg|jpeg))\b/g)].map(match => match[1])
  return [...new Set(paths.filter(asset => asset.startsWith(`${directory}/`)).map(asset => path.basename(asset)))].sort()
}

function checkApplied(applied, themes, context) {
  if (!Array.isArray(applied)) throw new Error(`${context}的 applied 必须为数组`)
  if (new Set(applied).size !== applied.length) error(`${context}的 applied 包含重复主题`)
  for (const id of applied) {
    if (!Object.hasOwn(themes, id)) error(`${context}标记了未知主题 ${id}`)
  }
}

function checkPage(page, app, theme, defaultTheme, themes) {
  const { route, applied, assets } = page
  checkApplied(applied, themes, route)
  if (!Array.isArray(assets) || !assets.every(asset => validAsset.test(asset)) || new Set(assets).size !== assets.length) {
    throw new Error(`${route} 的 assets 必须是无重复的图片文件名数组`)
  }
  const required = ['wxml', 'js', 'wxss', 'json'].map(ext => `${route}.${ext}`)
  if (!required.map(name => requireFile(miniapp, name, `${route} `)).every(Boolean)) return
  const markup = read(path.join(miniapp, `${route}.wxml`))
  const source = [markup, ...required.slice(1, 3).map(name => read(path.join(miniapp, name)))].join('\n')
  const classes = markup.match(/<view\b[^>]*\bclass=["']([^"']*)["']/)?.[1].split(/\s+/) || []
  const appliedDefault = applied.includes(defaultTheme)
  if (classes.includes(theme.className) !== appliedDefault) {
    error(`${route} 根节点的 ${theme.className} 与 applied 状态不一致`)
  }
  if (appliedDefault) {
    const settings = json(path.join(miniapp, `${route}.json`))
    for (const key of ['navigationBarBackgroundColor', 'backgroundColor']) {
      const actual = settings[key] ?? app.window?.[key]
      if (actual?.toUpperCase() !== theme.background.toUpperCase()) error(`${route} 的 ${key} 应为 ${theme.background}`)
    }
  }
  sameList(references(source, theme.assetDirectory), appliedDefault ? [...assets].sort() : [], `${route} 的主题图片`)
  for (const id of applied.filter(id => Object.hasOwn(themes, id))) {
    for (const asset of assets) requireFile(miniapp, `${themes[id].assetDirectory}/${asset}`, `${route} 的 ${id} `)
  }
}

function checkTabBar(tabBar, app, themes, defaultTheme) {
  checkApplied(tabBar.applied, themes, '底栏')
  const routes = tabBar.items.map(item => item.route)
  sameList(app.tabBar?.list.map(item => item.pagePath) || [], routes, 'app.json 的底栏路由与顺序')
  sameList(app.tabBar?.list.map(item => item.text) || [], tabBar.items.map(item => item.label), 'app.json 的底栏文字')
  const source = read(path.join(miniapp, 'custom-tab-bar/index.js'))
  const registrations = [...source.matchAll(/\{\s*path\s*:\s*['"]\/([^'"]+)['"][^}]*\}/g)]
  sameList(registrations.map(match => match[1]), routes, '自定义底栏路由与顺序')
  const theme = themes[defaultTheme]
  for (const item of tabBar.items) {
    const registration = registrations.find(match => match[1] === item.route)?.[0] || ''
    const hidden = /\bhidden\s*:\s*true\b/.test(registration)
    if (hidden !== Boolean(item.hidden)) error(`${item.route} 的底栏显隐与清单不一致`)
    if (item.hidden) continue
    if (registration.match(/\btext\s*:\s*['"]([^'"]+)['"]/)?.[1] !== item.label) error(`${item.route} 的底栏标题与清单不一致`)
    if (!validAsset.test(item.asset)) error(`${item.route} 未登记有效的底栏图标`)
    for (const id of tabBar.applied.filter(id => Object.hasOwn(themes, id))) {
      requireFile(miniapp, `${themes[id].assetDirectory}/${item.asset}`, `${item.route} 的 ${id} 底栏 `)
    }
    if (tabBar.applied.includes(defaultTheme)) {
      sameList(references(registration, theme.assetDirectory), [item.asset], `${item.route} 的底栏图标`)
    }
  }
}

function run() {
  const { values } = parseArgs({ options: { theme: { type: 'string' }, complete: { type: 'boolean' } } })
  const manifest = json(path.join(themeDirectory, 'skin-manifest.json'))
  const { version, defaultTheme, themes, tabBar, pages } = manifest
  if (version !== 1) throw new Error('不支持的皮肤清单版本')
  const selected = values.theme ?? defaultTheme
  if (!Object.hasOwn(themes, selected) || !Object.hasOwn(themes, defaultTheme)) throw new Error(`未知主题 ${selected}`)
  const app = json(path.join(miniapp, 'app.json'))
  const registered = [...app.pages, ...(app.subPackages || app.subpackages || []).flatMap(group => group.pages.map(route => `${group.root}/${route}`))]
  const documented = pages.map(page => page.route)
  if (new Set(documented).size !== documented.length) error('皮肤清单包含重复页面路由')
  for (const route of registered.filter(route => !documented.includes(route))) error(`新增页面未登记 ${route}`)
  for (const route of documented.filter(route => !registered.includes(route))) error(`皮肤清单保留已删除或改名的页面 ${route}`)

  for (const [id, theme] of Object.entries(themes)) {
    requireFile(themeDirectory, theme.badgeSource, `${id} 主题 `)
    if (id === defaultTheme || pages.some(page => page.applied?.includes(id)) || tabBar.applied?.includes(id)) {
      if (!/^[\w-]+$/.test(theme.className) || !/^#[\dA-Fa-f]{6}$/.test(theme.background) ||
          !/^assets\/[\w-]+$/.test(theme.assetDirectory)) throw new Error(`${id} 缺少有效的类名、背景色或图片目录`)
      if (requireFile(miniapp, theme.stylesheet, `${id} 主题 `) && id === defaultTheme) {
        const styles = read(path.join(miniapp, 'app.wxss'))
        if (!styles.includes(`"${theme.stylesheet}"`) && !styles.includes(`'${theme.stylesheet}'`)) error(`app.wxss 未导入 ${theme.stylesheet}`)
        if (!new RegExp(`\\.${theme.className}\\s*\\{`).test(read(path.join(miniapp, theme.stylesheet)))) {
          error(`${theme.stylesheet} 未声明 .${theme.className}`)
        }
      }
    }
  }

  for (const page of pages.filter(page => registered.includes(page.route))) checkPage(page, app, themes[defaultTheme], defaultTheme, themes)
  checkTabBar(tabBar, app, themes, defaultTheme)
  const pending = pages.filter(page => !page.applied.includes(selected))
  console.log(Object.entries(themes).map(([id, theme]) => `${theme.name} ${pages.filter(page => page.applied.includes(id)).length}/${registered.length}`).join(' · '))
  if (pending.length) console.log(`${themes[selected].name}待接入 ${pending.length} 页：${pending.map(page => page.name).join('、')}`)
  if (values.complete && (pending.length || !tabBar.applied.includes(selected))) error(`${themes[selected].name}仍有页面或底栏待接入`)
}

try {
  run()
} catch (exception) {
  error(exception.message)
}
if (errors.length) {
  for (const message of errors) console.error(`✗ ${message}`)
  process.exitCode = 1
} else {
  console.log('皮肤清单检查通过')
}
