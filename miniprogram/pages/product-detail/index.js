const { api, requireLogin, consumeAfterLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const app = getApp()

/** 成色枚举名 → 中文（ProductEnums.Cond；首页/收藏页同口径） */
const COND_TEXT = { NEW: '全新', LIKE_NEW: '几乎全新', LIGHT_USED: '轻微使用', HEAVY_USED: '明显使用' }

Page({
  data: {
    id: null,
    p: null,
    similar: [],         // 相似闲置
    sellerMetaText: '',  // 卖家副信息：学院 · 已成交 N 笔 · 楼栋（缺段省略）
    loading: true,
    error: false,
    current: 0,
    galleryH: 0,         // 画廊高度（rpx），0 = 用默认 640；由首图宽高比算出
    similarLoading: false, // 相似闲置加载态（骨架）
    favPop: false,       // 收藏成功弹跳动画开关
    // v1.3.1 登录引导弹窗（记录触发来源：buy/favorite）
    showLoginModal: false,
    demoMode: false,
    loginFrom: ''
  },

  onLoad(options) {
    this.setData({ id: options.id, demoMode: app.globalData.demoMode === true })
  },

  onShow() {
    this.load()
    // 登录页返回：执行「登录前想做的动作」（购买/收藏）
    const action = consumeAfterLogin()
    if (action === 'buy') {
      wx.navigateTo({ url: `/pages/order-confirm/index?productId=${this.data.id}` })
    } else if (action === 'favorite') {
      this.toggleFavorite()
    }
  },

  load() {
    this.setData({ loading: true, error: false })
    api.get(`/products/${this.data.id}`).then(p => {
      // images 是 ImageItem{url,...} 对象数组，解包后补全域名
      // （U01 契约：后端存相对路径 /mk/upload/...，小程序 image 需要完整 URL）
      const items = p.images || []
      const images = items.map(i => imgUrl((i && i.url) || i))
      // 画廊高度自适应：取第一张图的宽高比（后端 ImageItem 下发 width/height，
      // 缺尺寸时回落默认 640rpx）。竖图完整展示不被裁半，横图不拉高页面。
      const first = items[0] || {}
      let galleryH = 0
      if (first.width > 0 && first.height > 0) {
        const ratio = first.height / first.width
        // 夹在 3:4 竖图（853rpx）与 4:3 横图（480rpx）之间，极端比例不破版
        galleryH = Math.round(Math.min(Math.max(750 * ratio, 480), 853))
      }
      const now = Date.now()
      const isNew = p.publishedAt && (now - new Date(String(p.publishedAt).replace(' ', 'T')).getTime() < 24 * 3600 * 1000)
      this.setData({
        galleryH,
        current: 0,
        isNew,
        p: {
          ...p,
          images,
          // 主价/购入价走 money2（两位小数+千分位，设计稿 p05「¥1,980」口径）
          priceText: fmt.money2(p.price),
          origPriceText: p.origPrice ? fmt.money2(p.origPrice) : '',
          publishedText: fmt.timeHuman(p.publishedAt),
          // 契约：isFavorite / isOwner（不是 favorited / isMine）
          isFavorite: !!p.isFavorite,
          isOwner: !!p.isOwner
        },
        loading: false
      })
      // v3 精简：移除 AI 价格参考（UI 已下线），相似闲置统一拉取（浏览自己的商品也看同类）
      this.loadSimilar(p.categoryId)
    }).catch(e => {
      this.setData({ loading: false, error: true })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  /** 相似闲置：同分类取一批，去掉自己（加载态给骨架，失败静默隐藏区块） */
  loadSimilar(categoryId) {
    if (!categoryId) return
    this.setData({ similarLoading: true })
    api.get('/products', { categoryId, limit: 8 })
      .then(d => {
        const list = (d.list || [])
          .filter(x => String(x.id) !== String(this.data.id))
          .slice(0, 6)
          .map(x => ({
            ...x,
            cover: imgUrl(x.cover),
            priceText: fmt.money2(x.price),
            // 相似卡成色角标：后端 ListItem 只下发 condLevel 枚举名，前端映射（与首页同口径）
            condText: COND_TEXT[x.condLevel] || ''
          }))
        this.setData({ similar: list, similarLoading: false })
      })
      .catch(() => this.setData({ similarLoading: false }))
  },

  onSwiper(e) {
    this.setData({ current: e.detail.current })
  },

  preview(e) {
    const idx = e.currentTarget.dataset.idx
    const urls = this.data.p.images
    wx.previewImage({ current: urls[idx], urls })
  },

  async onFavorite() {
    // v1.3.1：未真登录先弹引导弹窗（不直接跳登录页）
    if (!(await requireLogin(null))) {
      this.setData({ showLoginModal: true, loginFrom: 'favorite' })
      return
    }
    this.toggleFavorite()
  },

  async toggleFavorite() {
    const wasFav = this.data.p.isFavorite
    try {
      if (wasFav) {
        await api.del(`/products/${this.data.id}/favorite`)
      } else {
        await api.post(`/products/${this.data.id}/favorite`)
      }
      this.setData({
        'p.isFavorite': !wasFav,
        'p.favoriteCount': Math.max(0, (this.data.p.favoriteCount || 0) + (wasFav ? -1 : 1)),
        // 收藏成功的弹跳动画（wxss @keyframes fav-pop）
        favPop: !wasFav
      })
      if (!wasFav) {
        // 动画只播一次：600ms 后复位，下次收藏再触发
        setTimeout(() => this.setData({ favPop: false }), 600)
      }
      wx.showToast({ title: wasFav ? '已取消收藏' : '已收藏', icon: 'none' })
    } catch (e) {
      wx.showToast({ title: e.message || '操作失败', icon: 'none' })
    }
  },

  onShareAppMessage() {
    const p = this.data.p
    // 转发卡片带商品首图（相对路径已由 imgUrl 补全，可直接用于分享封面）
    return {
      title: p ? `${p.title} ¥${p.priceText}` : '小短弓',
      path: `/pages/product-detail/index?id=${this.data.id}`,
      imageUrl: (p && p.images && p.images[0]) || ''
    }
  },

  async onBuy() {
    // v1.3.1：未真登录先弹引导弹窗（不直接跳登录页）
    if (!(await requireLogin(null))) {
      this.setData({ showLoginModal: true, loginFrom: 'buy' })
      return
    }
    wx.navigateTo({ url: `/pages/order-confirm/index?productId=${this.data.id}` })
  },

  async onDemoContact() {
    if (app.globalData.demoMode !== true || this._contactPending) return
    this._contactPending = true
    try {
      const contact = await api.get(`/products/${this.data.id}/contact`)
      const lines = []
      if (contact.phone) lines.push(`电话 ${fmt.maskPhone(contact.phone)}`)
      if (contact.wechat) lines.push(`微信 ${contact.wechat}`)
      if (contact.qq) lines.push(`QQ ${contact.qq}`)
      wx.showModal({
        title: '联系同学 · 演示',
        content: lines.join('\n') || '这条示例暂未填写联系方式。',
        showCancel: false
      })
    } catch (error) {
      wx.showToast({ title: error.message || '暂时无法获取联系方式', icon: 'none' })
    } finally {
      this._contactPending = false
    }
  },

  /* ---------------- 举报 / 卖家主页 ---------------- */

  /** 举报（合规）：先弹确认，确认后转客服会话（接口无举报上报端点，登记缺接口） */
  onReport() {
    if (app.globalData.demoMode) {
      wx.showToast({ title: '演示模式不会联系真实客服', icon: 'none' })
      return
    }
    wx.showModal({
      title: '举报该商品',
      content: '若商品信息不实、涉嫌违禁或欺诈，请通过客服提交举报，平台会尽快核实处理。',
      confirmText: '联系客服',
      success: res => {
        if (!res.confirm) return
        wx.openCustomerServiceChat &&
          wx.openCustomerServiceChat({
            extInfo: { url: '' },
            corpId: '',
            fail: () => wx.showToast({ title: '客服暂不可用，请稍后再试', icon: 'none' })
          })
      }
    })
  },

  /** 「更多 ›」：跳本商品分类的列表页 */
  goCategory() {
    const p = this.data.p
    if (p && p.categoryId) {
      wx.navigateTo({ url: `/pages/category/index?categoryId=${p.categoryId}` })
    } else {
      wx.navigateTo({ url: '/pages/category/index' })
    }
  },

  /* ---------------- 登录引导弹窗（v1.3.1） ---------------- */

  goLoginFromModal() {
    const from = this.data.loginFrom
    this.setData({ showLoginModal: false })
    // 带「登录后继续」动作：登录回来 onShow 自动购买/收藏
    requireLogin(from === 'buy' ? 'buy' : 'favorite')
  },

  closeLoginModal() {
    this.setData({ showLoginModal: false })
  },

  /** 卖家自己的商品 → 去我的发布管理 */
  onManage() {
    wx.navigateTo({ url: '/pages/my-listings/index' })
  },

  goSimilar(e) {
    const id = e.currentTarget.dataset.id
    wx.redirectTo({ url: `/pages/product-detail/index?id=${id}` })
  }
})
