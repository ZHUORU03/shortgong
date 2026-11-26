const { api, ensureAuth } = require('../../utils/request')
const app = getApp()

/** 未展开时默认展示的分组数（配合「查看全部学校」） */
const COLLAPSED_GROUPS = 6
/** 每个分组默认只渲染的学校数（V5 已 1365 所，不截断首屏要渲染上百行） */
const GROUP_PREVIEW = 5
/** 协议同意状态（本地留存：后端暂无同意记录接口） */
const AGREE_KEY = 'mk_school_agree'

Page({
  data: {
    kw: '',
    hot: [],
    groups: [],          // [{ letter, schools: [{ id, name, shortName, city, ini }] }]
    visibleGroups: [],   // 折叠后的展示用分组
    total: 0,
    from: '',            // 进入来源：profile=从我的页来
    hasActiveOrder: false,
    isGuest: false,      // 游客态：选校纯本地，不调服务端
    loading: true,
    loadError: false,
    agreed: false,       // 协议是否已同意（合规项：未同意不许选校）
    showAll: false,
    canMore: false,
    nearSchool: null     // 热门推荐卡（复用 hot[0]，不写「定位推测」）
  },

  onLoad(options = {}) {
    this._groupLimit = {}   // letter → 已展开的渲染上限
    this.setData({
      from: options.from || '',
      kw: options.kw || '',
      isGuest: !app.globalData.token
      // D2 合规（个保法）：协议不默认勾选、不回显历史勾选——每次进入都由用户手动勾。
      // AGREE_KEY 仅作为「已同意过」的提示依据，不再是勾选态来源
    })
    // 已有**完整**缓存的学校且不是主动来切校的（from=profile/发布兜底等场景需停留在本页）：
    // 直接回首页，不再强迫重选（学校本身有 mk_school 本地缓存，启动即恢复）
    // ⚠️ 判定必须 id + name 双有效：半截缓存（{id, name: undefined}）视为未选校，
    // 留在本页让用户重选，否则首页永远显示占位「选择学校」谁都修不好
    const cached = app.globalData.school
    if (cached && cached.id && cached.name && !options.from) {
      wx.switchTab({ url: '/pages/home/index' })
      return
    }
    this.load(options.kw || '')
    // 登录用户才需要预登录（切校接口 A05 要鉴权）；游客纯本地选校无需登录
    if (!this.data.isGuest) {
      ensureAuth().catch(() => {})
    }
  },

  load(kw) {
    const sequence = (this._schoolLoad || 0) + 1
    this._schoolLoad = sequence
    this.setData({ loading: true, loadError: false })
    // 后端契约（GET /schools）：{ groups: [{ letter, schools:[{id,name,shortName,city,isHot}] }], hot:[...], total }
    // 注意：分组键是**拼音首字母**不是省份；列表项也**不含**在售件数/同学数，这两项不要编。
    api.get('/schools', { kw }).then(data => {
      if (this._schoolLoad !== sequence) return
      const groups = (data.groups || []).map(g => ({
        letter: g.letter,
        schools: (g.schools || []).map(s => ({
          ...s,
          // 首字母块内容：优先短名（北大/清华），回退到名称前两字
          ini: s.shortName || (s.name || '').slice(0, 2)
        }))
      }))
      this.setData({
        groups,
        hot: data.hot || [],
        total: data.total || 0,
        // FR-105：有进行中订单时切校要弹提示（onPick 用它）。v1.2 重写本页时漏回写，
        // 导致该提示恒不触发。后端只在登录态返回该字段，匿名/缺字段时 false 是正确语义。
        hasActiveOrder: !!data.hasActiveOrder,
        loading: false
      })
      this.applyGroups()
      this.loadNear(sequence)
    }).catch(e => {
      if (this._schoolLoad !== sequence) return
      this.setData({ loading: false, loadError: true })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  /**
   * 热门推荐卡：复用 hot[0]，副行「热门推荐 · 共 N 件在售」。
   * 设计稿这里是「定位推测」，但 ct_school 没有经纬度、也没有 nearby 接口，
   * 宁可用真实热门数据换语义，也不编造地址。
   */
  loadNear(sequence) {
    const top = (this.data.hot || [])[0]
    if (!top) {
      this.setData({ nearSchool: null })
      return
    }
    this.setData({ nearSchool: { id: top.id, name: top.name, sub: '热门推荐' } })
    api.get(`/schools/${top.id}`).then(d => {
      if (this._schoolLoad !== sequence) return
      const n = d && typeof d.onSaleCount === 'number' ? d.onSaleCount : 0
      this.setData({
        nearSchool: { id: top.id, name: top.name, sub: n > 0 ? `热门推荐 · 共 ${n} 件在售` : '热门推荐' }
      })
    }).catch(() => {
      // 计数拿不到就只显示「热门推荐」，不影响进入
    })
  },

  /**
   * 折叠 / 展开：
   * - 分组数：默认 6 组，点「查看全部学校」后全量（搜索时自动全量）
   * - 组内行数：默认每组 5 所，点「查看本组全部 N 所」后该组全量
   * V5 数据量 1365 所，不截断一次 setData 约 300KB、首屏上百行，低端机会卡。
   */
  applyGroups() {
    const { groups, showAll, kw } = this.data
    const expanded = showAll || !!kw
    const shown = expanded ? groups : groups.slice(0, COLLAPSED_GROUPS)
    const visibleGroups = shown.map(g => {
      const limit = (this._groupLimit && this._groupLimit[g.letter]) || GROUP_PREVIEW
      return {
        letter: g.letter,
        total: g.schools.length,
        schools: g.schools.slice(0, limit),
        moreCount: Math.max(0, g.schools.length - limit)
      }
    })
    this.setData({
      visibleGroups,
      canMore: !expanded && groups.length > COLLAPSED_GROUPS
    })
  },

  expandGroup(e) {
    const letter = e.currentTarget.dataset.letter
    if (!letter) return
    this._groupLimit[letter] = Number.MAX_SAFE_INTEGER
    this.applyGroups()
  },

  onShowAll() {
    this.setData({ showAll: true })
    this.applyGroups()
  },

  onSearchInput(e) {
    const kw = e.detail.value
    this.setData({ kw })
    clearTimeout(this._t)
    this._t = setTimeout(() => this.load(kw), 300)
  },

  onUnload() {
    clearTimeout(this._t)
    this._schoolLoad = (this._schoolLoad || 0) + 1
  },

  retrySchools() { this.load(this.data.kw) },

  /** 协议勾选（真状态，落本地；未同意不允许选校） */
  onToggleAgree() {
    const agreed = !this.data.agreed
    this.setData({ agreed })
    if (app.globalData.demoMode) return
    try {
      wx.setStorageSync(AGREE_KEY, agreed ? '1' : '')
    } catch (err) {
      // storage 失败不影响本次会话的勾选状态
    }
  },

  goAgreement() {
    wx.navigateTo({ url: '/pages/agreement/index' })
  },

  onPick(e) {
    const { id, name } = e.currentTarget.dataset
    if (!this.data.agreed) {
      // 合规：未同意不许选校。必须用弹层而不是 toast —— 列表项与底部协议条贴得很近，
      // 一闪而过的 toast 极易被忽略，用户会以为「点了学校但没反应」
      wx.showModal({
        title: '请先同意用户协议',
        content: '勾选页面底部的《小短弓用户协议》与《隐私政策》后，才能选择学校。',
        showCancel: false,
        confirmText: '我知道了'
      })
      return
    }
    // 数据兜底：dataset 没有 id/name 说明列表渲染异常，发请求只会写脏学校
    if (!id || !name) {
      wx.showToast({ title: '学校信息异常，请重新选择', icon: 'none' })
      return
    }
    if (this.data.hasActiveOrder) {
      // FR-105：有进行中订单不阻断，但提示
      wx.showModal({
        title: '切换学校',
        content: '你有进行中的订单，切换学校不影响已有订单。',
        confirmText: '继续切换',
        success: r => { if (r.confirm) this.doPick(id, name) }
      })
      return
    }
    this.doPick(id, name)
  },

  async doPick(id, name) {
    // 入口再守一道：任何一条路径都不许把 {id: undefined, name: undefined} 写进全局
    if (!id || !name) {
      wx.showToast({ title: '学校信息异常，请重新选择', icon: 'none' })
      return
    }
    // 游客：学校只存本地（登录时由 login 页同步到服务端），不调任何鉴权接口
    if (this.data.isGuest) {
      const saved = app.setSchool({ id, name })
      if (!saved || !saved.name) {
        wx.showToast({ title: '选择失败，请重试', icon: 'none' })
        return
      }
      wx.showToast({ title: '已选择 ' + saved.name, icon: 'none' })
      setTimeout(() => {
        if (this.data.from === 'profile') {
          wx.navigateBack()
        } else {
          wx.switchTab({ url: '/pages/home/index' })
        }
      }, 600)
      return
    }
    // 登录用户：走 A05 换校（重签 token）
    try {
      await ensureAuth()   // 兜底：登录没完成就点学校时先补
      const data = await api.put('/user/school', { schoolId: id })
      // 换校重签 token（契约：schoolId 进 token）
      if (data && data.token) app.setToken(data.token)
      // 校名以服务端返回的 school 为准（A05 返回 Brief{id,name,shortName}），
      // 拿不到才回落到列表项上的 name
      const s = (data && data.school) || {}
      const saved = app.setSchool({ id: s.id || id, name: s.name || name })
      if (!saved || !saved.name) {
        wx.showToast({ title: '已切换学校，请重新选择', icon: 'none' })
        return
      }
      wx.showToast({ title: '已选择 ' + saved.name, icon: 'none' })
      setTimeout(() => {
        if (this.data.from === 'profile') {
          wx.navigateBack()
        } else {
          wx.switchTab({ url: '/pages/home/index' })
        }
      }, 600)
    } catch (e) {
      wx.showToast({ title: e.message || '选择失败', icon: 'none' })
    }
  }
})
