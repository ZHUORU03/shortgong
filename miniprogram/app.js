/**
 * 小短弓全局状态。
 *
 * 登录模型（v1.2 游客浏览版，与后端契约一致）：
 * - **启动不静默登录**：游客可自由浏览学校、商品、求购广场
 * - token 7 天有效，无 refresh；401 + code 1002 时静默走 wx.login 重登录
 * - 游客选的学校存本地（mk_school），不带服务端身份；登录后沿用并走 A05 重签 token
 * - 写操作（购买/发布/收藏/发求购）由 requireLogin 拦截跳登录页，登录后自动继续原操作
 */
const config = require('./utils/config')

/** 学校缓存键：`{ id, name }` 是唯一被承认的形状 */
const SCHOOL_KEY = 'mk_school'

/**
 * 学校对象归一化：**id 与 name 必须同时有效**才认，否则返回 null。
 *
 * 为什么必须有这道闸：`{ id: 3, name: undefined }` 这种半截对象落盘后是 truthy，
 * 首页 `if (!school)` 会判成「已选校」→ 顶部永远显示占位「选择学校」且不再回落到
 * 选校页，用户重新选校也无从修好。所有写入与恢复都必须先过归一化。
 */
function normalizeSchool(raw) {
  if (!raw || typeof raw !== 'object') return null
  const id = raw.id
  if (id === undefined || id === null || id === '') return null
  const name = typeof raw.name === 'string' ? raw.name.trim() : ''
  if (!name) return null
  return { id, name }
}

App({
  onLaunch(options = {}) {
    const query = options.query || {}
    if (config.IS_LOCAL_SIMULATOR && query.demo === '1') {
      this.globalData.demoMode = true
      this.globalData.token = query.guest === '1' ? '' : 'xiaoduangong-demo-1'
      this.globalData.school = { id: 1, name: '北京大学' }
      return
    }
    // 静默把本地存的 token / 学校带上；token 有效性由第一个请求验证
    this.globalData.token = wx.getStorageSync('mk_token') || ''
    // 学校缓存先校验再认：脏缓存（历史半截对象）直接清掉、视为「未选校」，
    // 交给首页引导重选——这是脏状态的唯一自愈入口
    const cached = normalizeSchool(wx.getStorageSync(SCHOOL_KEY))
    if (!cached) {
      try { wx.removeStorageSync(SCHOOL_KEY) } catch (e) { /* 清缓存失败不影响启动 */ }
    }
    this.globalData.school = cached
  },

  globalData: {
    demoMode: false,
    token: '',
    school: null, // { id, name } —— 游客与登录态共用；游客=纯本地，登录=token 签发
    userInfo: null,
    __afterLogin: null // 登录成功后待执行的动作（requireLogin 拦截时暂存）
  },

  isLogged() {
    return !!this.globalData.token
  },

  setToken(token) {
    this.globalData.token = token
    if (!this.globalData.demoMode) wx.setStorageSync('mk_token', token)
  },

  /**
   * 写入全局 + 本地的当前学校。**带校验**，返回真正生效的学校对象（可能等于旧值）。
   *
   * - id 与 name 都有效：正常写入并落盘
   * - name 为空 / 非对象 / undefined：整次**忽略**，不覆盖已有的完整学校
   * - 显式传 `null`：清空（注销账号等场景），同时删掉本地缓存
   *
   * @param {{id: number|string, name: string}|null} school 待写入的学校
   * @returns {{id: number|string, name: string}|null} 生效后的学校
   */
  setSchool(school) {
    const prev = this.globalData.school || null
    // 只有**显式传 null** 才算清空。`undefined` 必须走「无效写入」分支：
    // 否则任何 setSchool(maybeUndefined) —— 例如某个字段读失败、接口没回 school ——
    // 都会静默把内存与缓存里的学校一起抹掉，等于亲手制造回「选择学校」的脏状态
    if (school === null) {
      this.globalData.school = null
      if (!this.globalData.demoMode) {
        try { wx.removeStorageSync(SCHOOL_KEY) } catch (e) { /* 落盘失败不影响内存态 */ }
      }
      return null
    }
    const next = normalizeSchool(school)
    if (!next) {
      // 半截写入（name 为空 / 非对象 / undefined）：整次忽略，保留已有完整学校
      // （有校名总比「选择学校」好，且首页据此不会把用户弹回选校页）
      return prev
    }
    // 幂等：同一所学校不重复写盘
    if (prev && String(prev.id) === String(next.id) && prev.name === next.name) return prev
    this.globalData.school = next
    if (!this.globalData.demoMode) {
      try { wx.setStorageSync(SCHOOL_KEY, next) } catch (e) { /* 落盘失败不影响本次会话 */ }
    }
    return next
  }
})
