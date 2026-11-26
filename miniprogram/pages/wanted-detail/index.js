const { api, requireLogin, consumeAfterLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const { isSkillCategory, formatWantedBudget } = require('../../utils/wanted-category')

Page({
  data: {
    id: '',
    w: null,
    similar: [],       // 本校相似在售（/products/search 按分类拉，最多 2 条）
    isMine: false,
    loading: true,
    error: false
  },

  onLoad(options) {
    this.setData({ id: options.id || '' })
  },

  async onShow() {
    const contactPending = consumeAfterLogin() === 'contact'
    await this.load()
    if (contactPending && this.data.w && !this.data.error) this.doContact()
  },

  load() {
    this.setData({ loading: true, error: false })
    return api.get(`/wanted/${this.data.id}`).then(w => {
      const isSkill = isSkillCategory(w.categoryName)
      this.setData({
        w: {
          ...w,
          isSkill,
          budgetText: formatWantedBudget(w),
          canRepublish: (w.actions || []).includes('REPUBLISH'),
          timeText: fmt.timeHuman(w.publishAt || w.createdAt)
        },
        isMine: !!w.isMine,
        loading: false
      })
      if (!isSkill) this.loadSimilar(w)
    }).catch(e => {
      this.setData({ loading: false, error: true })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  /** 本校相似在售（p22 .sim 区块）：后端无互推接口/matchCount 字段，
   *  用商品搜索按同分类真实拉取（分类必填的求购才拉；标题词太长会零结果，不用） */
  loadSimilar(w) {
    if (!w.categoryId) return
    api.get('/products', { categoryId: w.categoryId, limit: 3 })
      .then(d => {
        const items = (d.list || []).slice(0, 2)
          .map(p => ({ ...p, cover: imgUrl(p.cover), priceText: fmt.money(p.price), timeText: fmt.timeHuman(p.createTime) }))
        this.setData({ similar: items })
      }).catch(() => {})   // 相似推荐是增值区块，失败静默
  },

  /** 联系 TA（频控 10 次/日，后端 1001 拦截）。游客先登录 */
  async onContact() {
    if (!(await requireLogin('contact'))) return
    this.doContact()
  },

  async doContact() {
    if (this._contactPending) return
    this._contactPending = true
    try {
      const d = await api.post(`/wanted/${this.data.id}/contact`)
      const app = getApp()
      const options = []
      if (/^1[3-9]\d{9}$/.test(d.phone || '')) {
        options.push({
          label: `拨打 ${fmt.maskPhone(d.phone)}`,
          run: () => {
            if (app.globalData.demoMode) wx.showToast({ title: '演示环境不拨打电话', icon: 'none' })
            else wx.makePhoneCall({ phoneNumber: d.phone })
          }
        })
      }
      if (d.wechat) options.push({ label: `复制微信号 ${d.wechat}`, run: () => wx.setClipboardData({ data: d.wechat }) })
      if (d.qq) options.push({ label: `复制 QQ 号 ${d.qq}`, run: () => wx.setClipboardData({ data: d.qq }) })
      if (!options.length) {
        wx.showToast({ title: '暂未提供联系方式', icon: 'none' })
        return
      }
      wx.showActionSheet({
        itemList: options.map(option => option.label),
        success: ({ tapIndex }) => options[tapIndex].run()
      })
    } catch (e) {
      wx.showToast({ title: e.message || '获取失败', icon: 'none' })
    } finally {
      this._contactPending = false
    }
  },

  async onResolve() {
    const { w } = this.data
    const confirm = await new Promise(r => wx.showModal({
      title: '标记已解决',
      content: `求购「${w.title}」将关闭，不再显示在广场。`,
      confirmText: '已解决',
      success: res => r(res.confirm)
    }))
    if (!confirm) return
    try {
      await api.post(`/wanted/${this.data.id}/resolve`)
      wx.showToast({ title: '已解决', icon: 'success' })
      this.load()
    } catch (e) {
      wx.showToast({ title: e.message || '操作失败', icon: 'none' })
    }
  },

  /** 关闭（WantedController 有 POST /{id}/close；发布人主动关，区别于过期） */
  async onClose() {
    const { w } = this.data
    const confirm = await new Promise(r => wx.showModal({
      title: '关闭求购',
      content: `关闭后「${w.title}」不再显示在广场，且不可恢复为有效。`,
      confirmText: '关闭',
      success: res => r(res.confirm)
    }))
    if (!confirm) return
    try {
      await api.post(`/wanted/${this.data.id}/close`)
      wx.showToast({ title: '已关闭', icon: 'none' })
      this.load()
    } catch (e) {
      wx.showToast({ title: e.message || '操作失败', icon: 'none' })
    }
  },

  async onRepublish() {
    // 重发是本人操作（能进这页点这个按钮的必然已登录），直接调用
    try {
      const d = await api.post(`/wanted/${this.data.id}/republish`)
      wx.showToast({ title: '已重新发布', icon: 'success' })
      setTimeout(() => wx.redirectTo({ url: `${route.ROUTES.wanted}?id=${d.id}` }), 600)
    } catch (e) {
      wx.showToast({ title: e.message || '操作失败', icon: 'none' })
    }
  },

  /** 我有，去发布：预填分类与预算上限（发布页是 tabBar，switchTab 不带参 → 全局暂存） */
  goPublishProduct() {
    const { w } = this.data
    getApp().globalData.publishPreset = {
      fromWanted: w.id,
      categoryId: w.categoryId || null
    }
    wx.switchTab({ url: '/pages/publish/index' })
  },

  goSim(e) {
    wx.navigateTo({ url: `${route.ROUTES.product}?id=${e.currentTarget.dataset.id}` })
  },

  goSearchMore() {
    const { w } = this.data
    wx.navigateTo({ url: `/pages/search/index?kw=${encodeURIComponent(w.categoryName || '')}&categoryId=${w.categoryId || ''}` })
  }
})
