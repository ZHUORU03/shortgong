const { api, clearAuth, isExplicitLogged, AUTH_STORAGE_KEYS } = require('../../utils/request')
const app = getApp()

Page({
  data: {
    me: {},
    agreementVersion: '',
    alertSummary: '',
    cacheSize: '',
    version: 'v1.0',
    schoolName: '',
    logged: false,
    demoMode: false,
    contactPhone: '',
    serviceHours: '9:00–21:00',
    submitting: false
  },

  onShow() {
    this.setData({
      logged: isExplicitLogged(),
      demoMode: app.globalData.demoMode === true,
      schoolName: app.globalData.school ? app.globalData.school.name : ''
    })
    this.loadMe()
    this.loadConfigs()
    if (!this.data.demoMode) this.loadCacheSize()
    this.loadAlertSummary()
  },

  loadMe() {
    // 游客态不要打鉴权接口：401 会触发 request 层的静默 doLogin，凭空造出一个
    // 「有 token 但没有真登录标记」的孤儿身份，用户再进「我的」就判成游客。
    // 判定用真登录标记（isExplicitLogged），孤儿 token 在此同样视为游客
    if (!isExplicitLogged()) { this.setData({ me: {} }); return }
    // UserVO.Profile 契约：school 是 Brief{id,name,shortName}，hasPhone/phoneTail 脱敏
    api.get('/user/me').then(me => this.setData({ me })).catch(() => {})
  },

  loadConfigs() {
    // 协议版本/客服电话/运营信息均来自公开配置（后端无 GET /user/agreement；
    // 登录时 UserService 自动同步协议版本，登录态即可视为已同意）
    api.get('/configs/public').then(c => {
      if (!c) return
      this.setData({
        agreementVersion: c.agreementVersion || '',
        contactPhone: c.contactPhone || '',
        serviceHours: '9:00–21:00'
      })
      if (c.privacyUrl) this._privacyUrl = c.privacyUrl
      if (c.agreementUrl) this._agreementUrl = c.agreementUrl
    }).catch(() => {})
  },

  loadCacheSize() {
    // wx.getStorageInfoSync：currentSize/currentLimit 单位 KB
    try {
      const info = wx.getStorageInfoSync()
      const kb = info.currentSize || 0
      this.setData({ cacheSize: kb >= 1024 ? `${(kb / 1024).toFixed(1)} MB` : `${kb} KB` })
    } catch (e) {
      this.setData({ cacheSize: '0 KB' })
    }
  },

  loadAlertSummary() {
    // 提醒设置 cell 副值：已订阅的关键词/分类数（M05，失败静默）。
    // 同 loadMe：真登录标记判定，孤儿 token 不打鉴权接口
    if (!isExplicitLogged()) { this.setData({ alertSummary: '' }); return }
    api.get('/subscriptions').then(d => {
      const kw = (d.keywords || []).length
      const cat = (d.categories || []).length
      this.setData({ alertSummary: kw + cat > 0 ? `关键词 ${kw} 个 · 分类 ${cat} 个` : '未订阅' })
    }).catch(() => this.setData({ alertSummary: '' }))
  },

  goProfile() {
    wx.switchTab({ url: '/pages/profile/index' })
  },
  goSchool() {
    wx.navigateTo({ url: '/pages/school-select/index?from=profile' })
  },
  goAlert() {
    wx.navigateTo({ url: '/pages/alert-settings/index' })
  },
  onAgreement() {
    wx.navigateTo({ url: '/pages/agreement/index' })
  },
  onPrivacy() {
    // 隐私政策：有 URL 走 webview 复用 agreement 页承载；没有就跳协议页（同源内容）
    if (this._privacyUrl) {
      wx.navigateTo({ url: `/pages/agreement/index?url=${encodeURIComponent(this._privacyUrl)}` })
    } else {
      wx.navigateTo({ url: '/pages/agreement/index' })
    }
  },
  onAbout() {
    wx.showModal({
      title: '关于小短弓',
      content: `小短弓 ${this.data.version}\n同校同学可以分享闲置、发布求购。学校由学生自行选择。`,
      showCancel: false,
      confirmText: '知道了'
    })
  },
  onCallService() {
    const phone = this.data.contactPhone
    if (!phone) { wx.showToast({ title: '客服电话未配置', icon: 'none' }); return }
    wx.makePhoneCall({ phoneNumber: phone }).catch(() => {})
  },
  onClearCache() {
    if (app.globalData.demoMode) return
    wx.showModal({
      title: '清除缓存',
      content: '将清除本地缓存的图片与临时数据，不影响账号与订单。',
      confirmText: '清除',
      success: res => {
        if (!res.confirm) return
        // 保留整套登录态键（AUTH_STORAGE_KEYS），只清图片/临时缓存。
        // ⚠️ 曾经手写 ['mk_token','mk_school'] 漏掉 mk_logged_explicit，
        // 清一次缓存就变成「有 token 但判游客」——profile 显示未登录。
        try {
          const keep = {}
          AUTH_STORAGE_KEYS.forEach(k => { keep[k] = wx.getStorageSync(k) })
          wx.clearStorageSync()
          Object.keys(keep).forEach(k => { if (keep[k]) wx.setStorageSync(k, keep[k]) })
          this.loadCacheSize()
          wx.showToast({ title: '已清除', icon: 'success' })
        } catch (e) {
          wx.showToast({ title: '清除失败', icon: 'none' })
        }
      }
    })
  },

  /** 手机号绑定（微信「手机号快捷验证」回调，code 换后四位；POSP 契约 POST /user/phone） */
  onGetPhone(e) {
    if (app.globalData.demoMode) return
    const code = e.detail && e.detail.code
    if (!code) return   // 用户取消授权
    api.post('/user/phone', { code }).then(d => {
      wx.showToast({ title: '已绑定', icon: 'success' })
      this.loadMe()
    }).catch(err => wx.showToast({ title: err.message || '绑定失败', icon: 'none' }))
  },

  async onLogout() {
    const go = await new Promise(r => wx.showModal({
      title: '退出登录',
      content: '退出后需要重新登录才能下单、发布。',
      confirmText: '退出',
      success: res => r(res.confirm)
    }))
    if (!go) return
    try { await api.post('/user/logout') } catch (e) { /* 清态即达成目的 */ }
    // 必须用 clearAuth：只清 token 会把「真登录」标记与手机号核实缓存留下来，
    // 之后任何一次静默续期都会让账号「复活」成已登录（伪登录）
    clearAuth()
    wx.showToast({ title: '已退出', icon: 'none' })
    setTimeout(() => wx.switchTab({ url: '/pages/home/index' }), 600)
  },

  /** 注销：不可逆，必须弹层说清后果（§10.4）。p19 规格：独立居中 danger 卡，不与退出同组 */
  async onDelete() {
    if (app.globalData.demoMode || this.data.submitting) return
    // 游客守卫：无真登录标记时不发请求。DELETE 会触发 request 层静默 doLogin，
    // 等于「没登录却注销了真实账号」——注销是写操作，必须先有主动登录
    if (!isExplicitLogged()) {
      wx.showToast({ title: '请先登录', icon: 'none' })
      return
    }
    const go = await new Promise(r => wx.showModal({
      title: '注销账号',
      content: '注销后：所有在售商品将下架，订单记录匿名化，余额与未完成退款需先处理完毕。此操作不可恢复！',
      confirmText: '我再想想',
      cancelText: '仍要注销',
      success: res => r(res.cancel === true), // confirm 是「我再想想」
      fail: () => r(false)
    }))
    if (!go) return
    this.setData({ submitting: true })
    try {
      // 契约 A08：confirmText 必传且必须等于「注销」，漏传会被参数校验挡回 1001
      await api.del('/user/account', { confirmText: '注销' })
      // 统一走 clearAuth（2026-10-27）：原手动清理漏了内存 _phoneChecked，
      // 同微信重新注册的新号可能继承「已绑号」缓存、绕过手机号门槛
      clearAuth()
      // 走 setSchool(null)：内存态与 mk_school 一起清，避免两边不一致
      app.setSchool(null)
      wx.clearStorageSync()
      wx.showToast({ title: '已注销', icon: 'none' })
      setTimeout(() => wx.switchTab({ url: '/pages/home/index' }), 800)
    } catch (e) {
      wx.showToast({ title: e.message || '注销失败，请稍后重试', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  }
})
