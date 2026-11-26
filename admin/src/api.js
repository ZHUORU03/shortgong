// 统一请求封装：token 注入、错误码提示、401 跳登录
import { resetMenusReady } from './router'

const TOKEN_KEY = 'mk_admin_token'
const MENUS_KEY = 'mk_admin_menus'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}
export function setToken(t) {
  localStorage.setItem(TOKEN_KEY, t)
}
export function clearToken() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(MENUS_KEY)
  // 401 属于会话失效：路由守卫的首拉标记必须一并重置，
  // 否则同一会话内换账号登录不会重新拉 /admin/me（menusReady 仍为 true）
  resetMenusReady()
}

/**
 * /admin/me 菜单缓存：登录成功与 Layout 首拉成功时写入，登出/401 清除。
 * 路由守卫据此判定「该路由是否在当前管理员菜单里」（超管专属页如 /admins /roles）。
 */
export function getMenus() {
  try {
    const raw = localStorage.getItem(MENUS_KEY)
    const list = raw ? JSON.parse(raw) : []
    return Array.isArray(list) ? list : []
  } catch {
    return []
  }
}
export function setMenus(menus) {
  localStorage.setItem(MENUS_KEY, JSON.stringify(Array.isArray(menus) ? menus : []))
}

/**
 * 首拉 /admin/me 的单飞 Promise（模块级缓存）。
 *
 * 守卫与页面并发触发首拉时只发一次请求；刷新直连超管页时守卫 await 它完成后再判定，
 * 避免「me 未返回就放行」的时序洞。失败（401/网络）返回 []，由守卫按无菜单处理。
 */
let mePromise = null
export function fetchMenus() {
  if (!mePromise) {
    mePromise = get('/mk/api/admin/me')
      .then(data => {
        const menus = (data && data.menus) || []
        setMenus(menus)
        return menus
      })
      .catch(() => {
        // 401 已由 doRequest 统一跳登录；这里给守卫一个可 await 的空结果
        return []
      })
      .finally(() => { mePromise = null })
  }
  return mePromise
}

async function doRequest(method, url, body, opts = {}) {
  const headers = { 'Content-Type': 'application/json' }
  const token = getToken()
  if (token) headers.Authorization = 'Bearer ' + token
  const resp = await fetch(url, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  // CSV 导出等非 JSON 响应直接透传
  if (opts.raw) return resp
  let data = null
  try {
    data = await resp.json()
  } catch {
    data = { code: resp.status, message: 'HTTP ' + resp.status }
  }
  if (resp.status === 401 || data.code === 1002) {
    clearToken()
    if (!location.hash.includes('/login')) location.hash = '#/login'
    return Promise.reject(data)
  }
  if (data.code !== 0) {
    // ElMessage 全局注册了 ElementPlus，这里抛给调用方统一提示
    return Promise.reject(data)
  }
  return data.data
}

export const get = (url) => doRequest('GET', url)
export const post = (url, body) => doRequest('POST', url, body)
export const put = (url, body) => doRequest('PUT', url, body)
export const del = (url) => doRequest('DELETE', url)

/** 把参数对象拼成 query（跳过空值） */
export function qs(params) {
  const pairs = Object.entries(params || {})
    .filter(([, v]) => v !== undefined && v !== null && v !== '')
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
  return pairs.length ? '?' + pairs.join('&') : ''
}
