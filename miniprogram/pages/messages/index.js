const { api, requireLogin } = require('../../utils/request')
const fmt = require('../../utils/fmt')
const { resolveTargetPath } = require('../../utils/order-route')
const app = getApp()

const TYPE_NAMES = { TRADE: '交易', SYSTEM: '系统', ALERT: '提醒' }
const TYPES = [
  { id: '', name: '全部' },
  ...Object.entries(TYPE_NAMES).map(([id, name]) => ({ id, name }))
]

function formatNotice(notice) {
  const typeText = TYPE_NAMES[notice.type] || TYPES[Number(notice.type)]?.name || '通知'
  return { ...notice, typeText, timeText: fmt.timeHuman(notice.createdAt) }
}

Page({
  data: {
    types: TYPES,
    type: '',
    list: [],
    cursor: '',
    hasMore: false,
    unread: { total: 0 },
    loading: true,
    loadingMore: false,
    markingAll: false,
    error: false,
    guest: false
  },

  onShow() {
    const tabBar = this.getTabBar && this.getTabBar()
    if (tabBar) {
      tabBar.setData({ selected: 3 })
      tabBar.syncUnread()
    }
    if (!app.globalData.token) {
      this.noticeRequest = null
      this.setData({
        loading: false,
        loadingMore: false,
        guest: true,
        list: [],
        unread: { total: 0 },
        hasMore: false
      })
      return
    }
    this.setData({ guest: false })
    this.loadUnread()
    this.refresh()
  },

  onLoginTap() {
    requireLogin(null)
  },

  loadUnread() {
    if (!app.globalData.token) return
    api.get('/messages/unread-count').then(unread => {
      if (!app.globalData.token) return
      this.setData({ unread })
      const tabBar = this.getTabBar && this.getTabBar()
      if (tabBar) tabBar.setData({ unread: unread.total || 0 })
    }).catch(() => {})
  },

  async refresh() {
    if (!app.globalData.token) return
    const request = {}
    this.noticeRequest = request
    this.setData({ loading: true, error: false, loadingMore: false })
    try {
      const data = await api.get('/messages', { type: this.data.type })
      if (this.noticeRequest !== request) return
      this.setData({
        list: (data.list || []).map(formatNotice),
        cursor: data.nextCursor || '',
        hasMore: !!data.hasMore,
        loading: false
      })
    } catch (err) {
      if (this.noticeRequest !== request) return
      this.setData({ loading: false, error: true })
    }
  },

  onType(e) {
    const type = e.currentTarget.dataset.type
    if (type === this.data.type) return
    this.setData({ type })
    this.refresh()
  },

  async onItem(e) {
    const { id, targetpath } = e.currentTarget.dataset
    try {
      await api.post(`/messages/${id}/read`)
      this.setData({ list: this.data.list.map(item => String(item.id) === String(id) ? { ...item, isRead: true } : item) })
      this.loadUnread()
      const url = resolveTargetPath(targetpath)
      if (url) wx.navigateTo({ url, fail: () => this.refresh() })
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  async onReadAll() {
    if (this.data.markingAll) return
    this.setData({ markingAll: true })
    try {
      await api.post('/messages/read-all', { type: this.data.type || undefined })
      this.loadUnread()
      this.refresh()
      wx.showToast({ title: '已标为已读', icon: 'none' })
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    } finally {
      this.setData({ markingAll: false })
    }
  },

  async onReachBottom() {
    if (!app.globalData.token || !this.data.hasMore || this.data.loading || this.data.loadingMore) return
    const request = this.noticeRequest
    this.setData({ loadingMore: true })
    try {
      const data = await api.get('/messages', { type: this.data.type, cursor: this.data.cursor })
      if (this.noticeRequest !== request) return
      this.setData({
        list: this.data.list.concat((data.list || []).map(formatNotice)),
        cursor: data.nextCursor || '',
        hasMore: !!data.hasMore
      })
    } catch (err) {
      if (this.noticeRequest === request) wx.showToast({ title: '加载更多通知失败', icon: 'none' })
    } finally {
      if (this.noticeRequest === request) this.setData({ loadingMore: false })
    }
  }
})
