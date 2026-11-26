const { api, requireLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const app = getApp()

// 成色 code → 中文（ProductEnums.Cond：1全新 2几乎全新 3轻微使用 4明显使用）。
// FavoriteItem.condLevel 是后端本次 S4 新下发的 int
const COND_TEXT = { 1: '全新', 2: '几乎全新', 3: '轻微使用', 4: '明显使用' }

Page({
  data: {
    list: [],          // 全量（用于「只看降价」本地过滤）
    viewList: [],      // 实际渲染
    droppedCount: 0,
    onlyDropped: false,
    cursor: '',
    hasMore: true,
    loading: true,
    loadingMore: false,
    error: false,
    guest: false    // 游客态：不请求鉴权接口（2026-10-27 三轮修复）
  },

  onShow() { this.refresh() },

  /** 游客跳登录（登录成功回本页自动加载） */
  onLoginTap() {
    requireLogin(null)
  },

  decorate(f) {
    const price = Number(f.price)
    const favPrice = f.priceOnFavorite == null ? null : Number(f.priceOnFavorite)
    const dropped = favPrice != null && price < favPrice
    return {
      ...f,
      // 相对路径 → 完整 URL（U01 契约）
      cover: imgUrl(f.cover),
      priceText: fmt.money(f.price),
      condText: COND_TEXT[f.condLevel] || '',
      // 划线价 = 收藏时价格，只在降价语境显示（§10.2）
      favPriceText: dropped ? fmt.money(f.priceOnFavorite) : '',
      dropAmount: dropped ? favPrice - price : 0,
      timeText: fmt.timeHuman(f.favoritedAt)
    }
  },

  applyView() {
    const { list, onlyDropped } = this.data
    const dropped = list.filter(x => x.dropAmount > 0)
    this.setData({
      droppedCount: dropped.length,
      viewList: onlyDropped ? dropped : list
    })
  },

  refresh() {
    // 游客守卫：无 token 不请求鉴权接口，否则 401 静默 doLogin 造孤儿 token
    if (!app.globalData.token) {
      this.setData({ loading: false, guest: true, list: [], viewList: [], hasMore: false })
      return
    }
    this.setData({ guest: false, loading: true, error: false })
    api.get('/favorites').then(data => {
      this.setData({
        list: (data.list || []).map(f => this.decorate(f)),
        cursor: data.nextCursor || '',
        hasMore: data.hasMore,
        loading: false
      })
      this.applyView()
    }).catch(() => this.setData({ loading: false, error: true }))
  },

  onShowAll() {
    this.setData({ onlyDropped: false })
    this.applyView()
  },

  onShowDropped() {
    this.setData({ onlyDropped: true })
    this.applyView()
  },

  async onRemove(e) {
    const { id } = e.currentTarget.dataset
    try {
      await api.del(`/products/${id}/favorite`)
      wx.showToast({ title: '已取消收藏', icon: 'none' })
      this.setData({ list: this.data.list.filter(x => String(x.productId) !== String(id)) })
      this.applyView()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  /** 失效商品置灰不跳（FR-903）：FavoriteItem.invalid=true 表示已下架/删除 */
  goDetail(e) {
    const { id, invalid } = e.currentTarget.dataset
    if (invalid === 'true' || invalid === true) return
    wx.navigateTo({ url: `${route.ROUTES.product}?id=${id}` })
  },

  onReachBottom() {
    if (!app.globalData.token || !this.data.hasMore || this.data.loading || this.data.loadingMore || this.data.error) return
    this.setData({ loadingMore: true })
    api.get('/favorites', { cursor: this.data.cursor }).then(data => {
      this.setData({
        list: this.data.list.concat((data.list || []).map(f => this.decorate(f))),
        cursor: data.nextCursor || '',
        hasMore: data.hasMore
      })
      this.applyView()
    }).catch(() => wx.showToast({ title: '加载更多收藏失败', icon: 'none' }))
      .finally(() => this.setData({ loadingMore: false }))
  }
})
