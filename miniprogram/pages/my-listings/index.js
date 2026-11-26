const { api, requireLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const { isSkillCategory } = require('../../utils/wanted-category')
const fmt = require('../../utils/fmt')
const app = getApp()

// /products/mine 的 status 参数要枚举名（ProductEnums.Status，parseMineStatus 按 valueOf 解析，
// 传数字会 1001）。后端已下发 statusText，这里只负责 tag 配色。
const ST_CLS = {
  ON_SALE: 'tag-ok',
  OFF_SHELF: 'tag-mute',
  TRADING: 'tag-info',
  SOLD: 'tag-info',
  VIOLATED: 'tag-mute',
  DELETED: 'tag-mute'
}

const FILTERS = [
  { key: '', label: '全部' },
  { key: 'ON_SALE', label: '在售' },
  { key: 'OFF_SHELF', label: '已下架' },
  { key: 'TRADING', label: '交易中' },
  { key: 'SOLD', label: '已售出' }
]

Page({
  data: {
    kind: 'item',
    status: '',   // ''=全部
    filters: FILTERS,
    counts: {},   // MineResult.counts：四键恒定存在（后端保证），seg 角标
    list: [],
    cursor: '',
    hasMore: true,
    loading: true,
    loadingMore: false,
    error: false,
    guest: false    // 游客态：不请求鉴权接口（2026-10-27 三轮修复）
  },

  onLoad(options) {
    if (options.type === 'wanted') this.setData({ kind: 'wanted' })
  },

  onShow() { this.refresh() },

  onUnload() { this._requestVersion = (this._requestVersion || 0) + 1 },

  /** 游客跳登录（登录成功回本页自动加载） */
  onLoginTap() {
    requireLogin(null)
  },

  refresh() {
    const version = this._requestVersion = (this._requestVersion || 0) + 1
    // 游客守卫：无 token 不请求鉴权接口，否则 401 静默 doLogin 造孤儿 token
    if (!app.globalData.token) {
      this.setData({ loading: false, loadingMore: false, guest: true, list: [] })
      return
    }
    this.setData({ guest: false, loading: true, loadingMore: false, error: false, list: [], cursor: '' })
    this.loadPage().then(data => {
      if (this._requestVersion !== version) return
      this.setData({
        counts: data.counts || {},
        list: data.list,
        cursor: data.nextCursor || '',
        hasMore: !!data.hasMore,
        loading: false
      })
    }).catch(() => {
      if (this._requestVersion === version) this.setData({ loading: false, error: true })
    })
  },

  async loadPage(cursor) {
    const { kind, status } = this.data
    if (kind === 'wanted') {
      const data = await api.get('/wanted/mine', { cursor })
      const list = (data.list || []).map(item => ({
        ...item,
        isSkill: isSkillCategory(item.categoryName),
        budgetText: item.budgetMin !== null && item.budgetMin !== undefined && item.budgetMin !== item.budgetMax
          ? `¥${fmt.money(item.budgetMin)}–¥${fmt.money(item.budgetMax)}`
          : `¥${fmt.money(item.budgetMax)}`,
        timeText: fmt.timeHuman(item.publishAt)
      }))
      return { ...data, list }
    }
    const data = await api.get('/products/mine', { status, cursor })
    const list = (data.list || []).map(item => ({
      ...item,
      cover: imgUrl(item.cover),
      priceText: fmt.money(item.price),
      statusCls: ST_CLS[item.status] || 'tag-mute',
      editable: item.status === 'ON_SALE' || item.status === 'OFF_SHELF'
    }))
    return { ...data, list }
  },

  onKind(e) {
    const kind = e.currentTarget.dataset.kind
    if (kind === this.data.kind) return
    this.setData({ kind, status: '' })
    this.refresh()
  },

  onStatus(e) {
    const s = e.currentTarget.dataset.status === this.data.status ? '' : e.currentTarget.dataset.status
    this.setData({ status: s })
    this.refresh()
  },

  onReachBottom() {
    const { hasMore, cursor, loading, loadingMore, error, guest } = this.data
    if (!hasMore || !cursor || loading || loadingMore || error || guest) return
    const version = this._requestVersion
    this.setData({ loadingMore: true })
    this.loadPage(cursor).then(data => {
      if (this._requestVersion !== version) return
      this.setData({
        list: this.data.list.concat(data.list),
        cursor: data.nextCursor || '',
        hasMore: !!data.hasMore,
        loadingMore: false
      })
    }).catch(() => {
      if (this._requestVersion !== version) return
      this.setData({ loadingMore: false })
      wx.showToast({ title: '加载失败，可以再试一次', icon: 'none' })
    })
  },

  onWantedDetail(e) {
    const { id } = e.currentTarget.dataset
    wx.navigateTo({ url: `${route.ROUTES.wanted}?id=${encodeURIComponent(id)}` })
  },

  async onToggleShelf(e) {
    const { id, status } = e.currentTarget.dataset
    const action = status === 'ON_SALE' ? 'off-shelf' : 'on-shelf'
    try {
      await api.post(`/products/${id}/${action}`)
      wx.showToast({ title: action === 'on-shelf' ? '已上架' : '已下架', icon: 'none' })
      this.refresh()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  /** 删除（二次确认，§10.4） */
  async onDelete(e) {
    const { id, title } = e.currentTarget.dataset
    const go = await new Promise(r => wx.showModal({
      title: '删除商品',
      content: `删除「${title}」？删除后不可恢复。`,
      confirmText: '删除',
      cancelText: '我再想想',
      success: res => r(res.confirm)
    }))
    if (!go) return
    try {
      await api.del(`/products/${id}`)
      wx.showToast({ title: '已删除', icon: 'none' })
      this.refresh()
    } catch (err) {
      wx.showToast({ title: err.message || '删除失败', icon: 'none' })
    }
  },

  /** 编辑：发布页是 tabBar（switchTab 不带参），编辑 id 经全局暂存，发布页 onShow 消费 */
  onEdit(e) {
    getApp().globalData.publishPreset = { editId: Number(e.currentTarget.dataset.id) }
    wx.switchTab({ url: '/pages/publish/index' })
  },

  /** 分享商品卡（actions.SHARE）：取封面首图，标题+价格话术 */
  onShare(e) {
    const { id, title, price } = e.currentTarget.dataset
    wx.showShareMenu({ menus: ['shareAppMessage', 'shareTimeline'] })
    // 小程序页面转发由 onShareAppMessage 承担；这里给轻提示引导用右上角菜单
    wx.showToast({ title: '点右上角「…」转发给同学', icon: 'none' })
  },

  /** 交易中/已售出 → 查看订单（actions.VIEW_ORDER）：订单号定位到订单详情 */
  onViewOrder(e) {
    const no = e.currentTarget.dataset.no
    if (!no) { wx.showToast({ title: '订单信息缺失', icon: 'none' }); return }
    wx.navigateTo({ url: route.resolveOrderDetailRoute(no, 'SELLER') })
  },

  /** 页面转发内容（分享按钮触发右上角菜单后走这里） */
  onShareAppMessage() {
    return { title: '小短弓 · 同校闲置与需求', path: '/pages/home/index' }
  },

  goPublish() {
    if (this.data.kind === 'wanted') {
      wx.navigateTo({ url: '/pages/publish-wanted/index?choose=1' })
      return
    }
    wx.switchTab({ url: '/pages/publish/index' })
  }
})
