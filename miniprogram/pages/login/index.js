const { explicitLogin, api, consumeAfterLogin, resetPhoneCheck } = require('../../utils/request')
const app = getApp()

Page({
  data: {
    redirect: '/pages/home/index',
    hasCallback: false,
    logging: false,
    demoMode: false,
    // v1.3 真用户门槛：登录后若未绑手机号，显示第二步（微信手机号授权）
    needPhone: false
  },

  onLoad(options) {
    this.setData({
      redirect: options.redirect ? decodeURIComponent(options.redirect) : '/pages/home/index',
      hasCallback: options.cb === '1',
      demoMode: app.globalData.demoMode === true
    })
  },

  onShow() {
    // 已带 token 进来（storage 有旧 token）：核对手机号状态，未绑则进入第二步
    if (app.globalData.token && !this.data.needPhone) {
      this.checkPhone()
    }
  },

  /** 第一步：微信一键登录（explicitLogin 打「真登录」标记） */
  async onLogin() {
    if (this.data.logging) return
    this.setData({ logging: true })
    try {
      await explicitLogin()
      // v1.3.2 自愈：token 里没有学校（旧 token 遗留/时序问题）时，先补 A05 再查手机号
      await this.ensureTokenSchool()
      // 登录成功：查手机号状态——没绑则留在本页进入第二步
      const me = await api.get('/user/me')
      if (me.hasPhone) {
        await this.syncGuestSchool()
        wx.showToast({ title: '登录成功', icon: 'success' })
        this.goBack()
      } else {
        this.setData({ needPhone: true, logging: false })
      }
    } catch (e) {
      wx.showToast({ title: e.message || '登录失败，请重试', icon: 'none' })
      this.setData({ logging: false })
    }
  },

  /**
   * v1.3.2 自愈：登录返回的 userInfo.schoolId 为空 = token 无学校。
   * 用本地缓存学校补 A05（换校重签）；本地也没有学校则回首页走选校引导。
   */
  async ensureTokenSchool() {
    const u = app.globalData.userInfo
    if (u && u.schoolId) return
    const guest = app.globalData.school
    if (guest && guest.id) {
      await this.syncGuestSchool()
    }
  },

  /**
   * 第二步：微信手机号授权（button open-type=getPhoneNumber）。
   * code 传给后端 POST /user/phone，后端调微信接口解密并落库（一号一手机，唯一键防重）。
   */
  async onPhone(e) {
    // 用户点「拒绝」：detail 无 code
    if (!e.detail || !e.detail.code) {
      wx.showToast({ title: '需要手机号授权才能交易', icon: 'none' })
      return
    }
    if (this.data.logging) return
    this.setData({ logging: true })
    try {
      await api.post('/user/phone', { code: e.detail.code })
      // 绑号成功 = 真用户达成：重置手机号核实缓存，requireLogin 后续直接放行
      resetPhoneCheck()
      // v1.3.2：绑号后同样自愈学校（绑号路径返回前必须保证 token 有学校）
      await this.ensureTokenSchool()
      await this.syncGuestSchool()
      wx.showToast({ title: '手机号已绑定', icon: 'success' })
      setTimeout(() => this.goBack(), 500)
    } catch (err) {
      wx.showToast({ title: err.message || '绑定失败，请重试' , icon: 'none' })
    } finally {
      this.setData({ logging: false })
    }
  },

  /** 已有 token 时核对手机号状态（storage 旧 token / 重复进登录页场景） */
  async checkPhone() {
    try {
      const me = await api.get('/user/me')
      if (!me.hasPhone) this.setData({ needPhone: true })
    } catch (e) { /* token 失效忽略，走正常登录流程 */ }
  },

  /**
   * 把游客选的学校同步进账号（A05 换校并重签 token）。
   * v1.3.2 修复：旧版在「token 里没有学校」时直接 return——那正是最需要同步的场景，
   * 导致无学校 token 永远不修复，发布/发求购全部 1007。
   * 现在三种情况都处理：
   *   1) 游客没选过学校 → 不动（交给首页选校引导）
   *   2) token 学校 = 游客学校 → 无需换校
   *   3) token 没学校 或 与游客学校不一致 → 调 A05 对齐并替换 token
   */
  async syncGuestSchool() {
    const guest = app.globalData.school
    if (!guest || !guest.id) return
    const u = app.globalData.userInfo
    const tokenSchoolId = u && u.schoolId
    if (tokenSchoolId && Number(guest.id) === Number(tokenSchoolId)) return
    try {
      const d = await api.put('/user/school', { schoolId: guest.id })
      // A05 返回新 token（带学校），必须替换本地，否则 1007 依旧
      if (d && d.token) app.setToken(d.token)
      // 校名优先取服务端返回的 school（Brief{id,name}），再回落游客本地值。
      // ⚠️ 不能用 guest.name 无条件覆盖：游客态若是脏对象会把已有校名抹成 undefined
      const s = (d && d.school) || {}
      app.setSchool({ id: s.id || guest.id, name: s.name || guest.name })
    } catch (e) { /* 换校失败不阻断登录，进首页后用户可再切 */ }
  },

  goBack() {
    const pages = getCurrentPages()
    if (pages.length > 1) {
      wx.navigateBack()
    } else {
      // 兜底：无上级页时回首页
      wx.reLaunch({ url: this.data.redirect })
    }
  },

  /** 用户不想登录，返回继续浏览（游客态继续有效） */
  onCancel() {
    this.goBack()
  },

  /** 协议可点（合规：用户同意前必须能查看协议全文） */
  goAgreement() {
    wx.navigateTo({ url: '/pages/agreement/index' })
  }
})
