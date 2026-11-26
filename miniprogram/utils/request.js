/**
 * 统一请求封装。
 *
 * 约定（与后端契约一致）：
 * - BASE_URL 统一在 utils/config.js（生产 /mk/api 已端到端验证）
 * - token 注入 Authorization: Bearer
 * - code !== 0 reject { code, message }；页面自行决定是否 toast
 * - 401（HTTP）或 code 1002：清 token 后重走登录，登录成功重放原请求（最多一次）
 *
 * ⚠️ 本模块被 app.js onLaunch require——模块加载时 App() 未执行完，
 * 顶层 getApp() 返回 undefined。必须在函数内部调用 getApp()。
 */
const config = require('./config')

function app() {
  return getApp()
}

function isDemo() {
  return config.IS_LOCAL_SIMULATOR && !!app().globalData.demoMode
}

function baseUrl() {
  return isDemo() ? config.DEMO_ORIGIN + '/mk/api' : config.BASE_URL
}

/**
 * 相对路径图片 URL → 完整 URL（U01 上传契约：后端只回 /mk/upload/... 相对路径）。
 * - 已是完整 url（http/https，编辑态回填的历史数据/本地临时文件）原样返回
 * - 以 / 开头的相对路径拼 IMG_BASE；空值安全返回原值（wxml wx:if 判空用）
 * 所有接口下发的图片字段（cover/images/avatar/proofImages）入 setData 前必须过这里。
 */
function imgUrl(u) {
  if (!u) return u
  if (/^https?:\/\//.test(u) || /^(wxfile|http):\/\//.test(u)) return u
  if (u.startsWith('/')) return (isDemo() ? config.DEMO_ORIGIN : config.IMG_BASE) + u
  return u
}

function rawRequest(method, path, data, token) {
  return new Promise((resolve, reject) => {
    wx.request({
      url: baseUrl() + path,
      method,
      data,
      header: {
        'Content-Type': 'application/json',
        Authorization: token ? 'Bearer ' + token : ''
      },
      success: res => resolve(res),
      fail: err => reject({ code: -1, message: '网络异常，请稍后再试', raw: err })
    })
  })
}

let _loginPromise = null   // 并发去重：多页同时触发登录只打一次

/**
 * v1.3 「真登录」标记：token 只证明请求能通过鉴权，不能证明「用户主动登录过」。
 * 旧版本启动静默登录会在 storage 留下孤儿 token——用它判 isLogged 会造成
 * 「我没点过登录却能发布」的伪登录。登录成功时打 explicit 标记；无标记的
 * token 仍可支撑游客续期请求，但写操作一律要求走登录页。
 */
const LOGGED_FLAG = 'mk_logged_explicit'
const PHONE_FLAG = 'mk_phone_checked'

/**
 * 登录态相关 storage 键（缺一个就会出「明明登录了却显示未登录」）。
 *
 * 事故背景（2026-10-27）：设置页「清除缓存」用 `wx.clearStorageSync()` 后只回填了
 * mk_token / mk_school，漏了标记键 → token 还在、请求照常通过鉴权，但
 * `isExplicitLogged()` 变 false，profile 的 `token && isExplicitLogged()` 判成游客态。
 * 今后任何"清缓存但保留登录"的逻辑必须用这个名单，不要再手写数组。
 */
const AUTH_STORAGE_KEYS = ['mk_token', 'mk_school', LOGGED_FLAG, PHONE_FLAG]

function markLogged() {
  if (isDemo()) return
  wx.setStorageSync(LOGGED_FLAG, '1')
}

function isExplicitLogged() {
  if (isDemo()) return !!app().globalData.token
  return !!wx.getStorageSync(LOGGED_FLAG)
}

/** 清登录态（退出登录/注销时调用）：token、真登录标记、手机号核实缓存一起清 */
function clearAuth() {
  if (!isDemo()) {
    wx.removeStorageSync('mk_token')
    wx.removeStorageSync(LOGGED_FLAG)
  }
  resetPhoneCheck()
  if (app().globalData) {
    app().globalData.token = ''
    app().globalData.userInfo = null
  }
}

function doLogin() {
  if (_loginPromise) return _loginPromise
  if (isDemo()) {
    _loginPromise = rawRequest('POST', '/auth/login', { agreementAccepted: true }, '')
      .then(handleBody)
      .then(({ token, user }) => {
        app().setToken(token)
        app().globalData.userInfo = user
        return token
      }).finally(() => { _loginPromise = null; doLogin._explicit = false })
    return _loginPromise
  }
  _loginPromise = new Promise((resolve, reject) => {
    wx.login({
      success: r => {
        // 契约 A01：agreementAccepted 必传，false 直接 1107 不建号。
        // 首次静默登录视为同意（协议页在「设置-用户协议」可随时查看，注销入口保留）
        rawRequest('POST', '/auth/login', { code: r.code, agreementAccepted: true }, '')
          .then(res => {
            const body = res.data
            if (res.statusCode === 200 && body.code === 0) {
              app().setToken(body.data.token)
              // v1.3：记录「用户主动完成过登录流程」——由登录页调用 doLogin 时传入
              if (doLogin._explicit) {
                markLogged()
                doLogin._explicit = false
              }
              // 登录返回带用户/学校信息：回填全局，供首页/我的页免请求渲染
              const u = body.data.user || {}
              app().globalData.userInfo = u
              if (u.schoolId) {
                // schoolName 由后端 LoginUser 一并返回；若为空，app.setSchool 会整次忽略，
                // 不会把已有校名抹成 undefined（该校名缺失时留给登录页 A05 兜底）
                app().setSchool({ id: u.schoolId, name: u.schoolName })
              }
              resolve(body.data.token)
            } else {
              reject(body)
            }
          })
          .catch(reject)
          .finally(() => { _loginPromise = null })
      },
      fail: () => { _loginPromise = null; reject({ code: -1, message: '微信登录失败' }) }
    })
  })
  return _loginPromise
}

/** 登录页专用：显式登录（打「真登录」标记），区别于 401 时的静默续期 */
function explicitLogin() {
  doLogin._explicit = true
  return doLogin()
}

/** 与现有 token 无关的匿名请求（登录本身、免鉴权广场） */
function anon(method, path, data) {
  return rawRequest(method, path, data, app().globalData.token).then(handleBody)
}

function handleBody(res) {
  const body = res.data || {}
  if (res.statusCode === 401 || body.code === 1002) {
    // 静默重登录一次后重放由 ensureAuth 层负责；这里直接报 401 语义
    return Promise.reject({ code: 1002, message: '登录已过期', httpStatus: res.statusCode })
  }
  if (body.code !== 0) {
    // 后端 Result 契约字段是 msg（不是 message）——曾经直接 reject(body)，
    // 全站 e.message 全是 undefined，用户永远只看到兜底文案「发布失败」。
    // 这里归一化成 message；1001 + data.errors（@Valid 字段级错误）优先取第一条字段文案。
    const errs = body.data && typeof body.data === 'object' ? body.data.errors : null
    const firstErr = errs && typeof errs === 'object' ? Object.values(errs)[0] : null
    return Promise.reject({ ...body, message: firstErr || body.msg || body.message || '请求失败' })
  }
  return body.data
}

/**
 * v1.2 游客浏览：浏览类接口（商品列表/搜索/求购广场/求购角标）在游客态
 * （无 token）自动带上本地学校的 guestSchoolId 参数；已登录时不带（后端以 token 为准，
 * 传了也会被忽略）。非浏览接口原样返回。在 api.get/post 入口调用（拿到裸 path）。
 * 参数名是 guestSchoolId（与后端 @RequestParam 对齐），不是 schoolId。
 */
const GUEST_SCHOOL_PATHS = ['/products', '/products/search', '/wanted']

function withGuestSchool(path, data) {
  if (app().globalData.token) return data
  const base = path.split('?')[0]
  const hit = GUEST_SCHOOL_PATHS.some(p => base === p || base.startsWith(p + '/'))
  if (!hit) return data
  if (!app().globalData.school || !app().globalData.school.id) return data
  if (data && data.guestSchoolId !== undefined) return data
  return { ...data, guestSchoolId: app().globalData.school.id }
}

async function request(method, path, data) {
  try {
    return await anon(method, path, data)
  } catch (e) {
    if (e.code === 1002 && !path.startsWith('/auth/')) {
      // token 失效：重登录后重放一次（游客参数已在 api.get/post 入口注入，重放沿用）
      await doLogin()
      return anon(method, path, data)
    }
    throw e
  }
}

/** 需要登录态的动作（下单、发布等）：先确保 token 存在 */
async function ensureAuth() {
  if (!app().globalData.token) {
    await doLogin()
  }
}

/**
 * 显式登录拦截（v1.3 真用户口径）：购买/发布/收藏等关键操作时调用。
 *
 * 「真登录」= 本地有「主动登录过」标记，且服务端确认已绑手机号（真用户）。
 * - 孤儿 token（旧版静默登录遗留）：无标记 → 引导到登录页补流程
 * - 标记存在但手机号状态未知：异步向服务端核实（真用户自愈；从未绑号 → 拦）
 *
 * @param afterLogin 登录成功后要执行的动作（字符串键或函数），存进全局由来源页消费
 * @returns {boolean} true = 已真登录可直接继续；false = 未真登录，已跳登录页
 */
async function requireLogin(afterLogin) {
  // 无 token：必拦
  if (!app().globalData.token) {
    return gotoLogin(afterLogin)
  }
  // 有 token 但无「主动登录」标记：先尝试自愈（标记丢失 ≠ 从没登录过），
  // 自愈不成立才按孤儿 token 拦截
  if (!isExplicitLogged()) {
    const healed = await healExplicitFlag()
    if (!healed) return gotoLogin(afterLogin)
  }
  // 有标记：首次会话向服务端核实手机号状态（结果缓存到内存）
  if (_phoneChecked === null) {
    try {
      const me = await api.get('/user/me')
      _phoneChecked = !!me.hasPhone
    } catch (e) {
      _phoneChecked = false
    }
    // 核实结果落盘缓存：本次会话不再重复请求
    if (!isDemo()) {
      try { wx.setStorageSync(PHONE_FLAG, _phoneChecked ? '1' : '0') } catch (err) {}
    }
  }
  if (!_phoneChecked) {
    // 登录了但没绑手机号 → 引导到登录页补授权（后端 1108 同口径）
    return gotoLogin(afterLogin)
  }
  return true
}

function gotoLogin(afterLogin) {
  if (afterLogin) {
    app().globalData.__afterLogin = afterLogin
  }
  wx.navigateTo({ url: '/pages/login/index' })
  return false
}

/** 手机号核实缓存：null=未核实。登录/绑号成功后必须重置 */
let _phoneChecked = null

/**
 * 「真登录」标记缺失自愈。
 *
 * 场景：token 还在、`mk_logged_explicit` 没了（历史版本清理逻辑漏保留、用户手动清缓存）。
 * 此时若直接判游客，用户会看到「明明登录了却显示未登录」，写操作也会被反复弹登录页。
 *
 * 判定依据：**已绑手机号的人必然走过登录页**（绑号只能在登录流程里完成），
 * 因此 `hasPhone=true` 就补标记；从未绑号的孤儿 token（旧版静默登录遗留）仍按游客处理，
 * 不破坏 v1.3「没主动登录过就不能发布」的口径。
 *
 * 三态返回（2026-10-27 二轮优化）：
 * - true  = 确认真登录（已补标记；并顺带缓存 `_phoneChecked=true`，
 *           requireLogin 的手机号核实分支直接跳过，省一次重复的 /user/me）
 * - false = 确认非真登录（无 token / 服务端明确说未绑号）
 * - null  = 网络异常无法确认。**此前 catch 里一并 return false**——后端抖一下
 *           就把已登录用户判成游客且无重试，是「登录了显示未登录」网络侧的直接根因。
 *           调用方按场景兜底：展示页（profile/publish）信 token 不踢人；写操作
 *           （requireLogin）照拦（安全第一）。
 *
 * @returns {Promise<boolean|null>}
 */
async function healExplicitFlag() {
  if (isExplicitLogged()) return true
  if (!app().globalData.token) return false
  try {
    const me = await api.get('/user/me')
    if (me && me.hasPhone) {
      markLogged()
      // 顺带缓存手机号核实结果：requireLogin 后续分支不再重复查同一个接口
      _phoneChecked = true
      try { wx.setStorageSync(PHONE_FLAG, '1') } catch (err) {}
      return true
    }
    return false
  } catch (e) {
    // 网络/服务异常 ≠ 确认未登录：返回 null 由调用方决定兜底口径
    return null
  }
}

function resetPhoneCheck() {
  _phoneChecked = null
  if (!isDemo()) {
    try { wx.removeStorageSync(PHONE_FLAG) } catch (e) {}
  }
}
/**
 * 登录页返回后，来源页 onShow 里调用：取回「登录前想做的动作」并清空。
 * 返回 null 表示没有待执行动作。
 */
function consumeAfterLogin() {
  const action = app().globalData.__afterLogin
  app().globalData.__afterLogin = null
  return action || null
}

const api = {
  // GET：先注入游客学校参数再拼 query（withGuestSchool 需要拿到裸 path 做匹配）
  get: (path, data) => {
    const merged = withGuestSchool(path, data || {})
    return request('GET', path + toQuery(merged))
  },
  post: (path, data) => request('POST', path, mergeGuestForPost(path, data)),
  put: (path, data) => request('PUT', path, data || {}),
  del: (path, data) => request('DELETE', path, data || {}),
  ensureAuth,
  doLogin
}

/** POST 浏览接口（求购广场无 GET/POST 之分时兜底）：同规则注入 */
function mergeGuestForPost(path, data) {
  return withGuestSchool(path, data || {})
}

/** 登录态判断与拦截（不依赖 api 对象，独立导出供页面用） */
const auth = { requireLogin }

function toQuery(data) {
  if (!data) return ''
  const pairs = Object.entries(data)
    .filter(([, v]) => v !== undefined && v !== null && v !== '')
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
  return pairs.length ? '?' + pairs.join('&') : ''
}

/** 文件上传（三处页面共用：凭证/退款/发布）：走 wx.uploadFile，手动带 token 与 JSON 解析 */
function upload(filePath) {
  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url: baseUrl() + '/upload/image',
      filePath,
      name: 'file',
      header: { Authorization: 'Bearer ' + app().globalData.token },
      success: res => {
        try {
          const body = JSON.parse(res.data)
          body.code === 0 ? resolve(body.data) : reject(body)
        } catch (e) {
          reject({ code: -1, message: '上传响应异常' })
        }
      },
      fail: () => reject({ code: -1, message: '上传失败，请检查网络' })
    })
  })
}

/**
 * 导出清单。**每个符号只出现一次**（2026-10-27 这里曾因粘贴事故出现
 * `... imgUrl }healExplicitFlag, imgUrl, AUTH_STORAGE_KEYS }` 的残尾，
 * 导致整个小程序加载失败白屏；改这一行后务必 `node --check utils/request.js`）。
 */
module.exports = {
  api, anon, doLogin, explicitLogin, ensureAuth, requireLogin, consumeAfterLogin,
  upload, isExplicitLogged, clearAuth, markLogged, resetPhoneCheck, healExplicitFlag,
  imgUrl, AUTH_STORAGE_KEYS
}
