const { api, requireLogin } = require('../../utils/request')
const { fetchStatus, authorizeFromPage } = require('../../utils/transfer-auth')
const fmt = require('../../utils/fmt')
const app = getApp()

// 结算状态 apiName（TradeEnums.SettleStatus，openapi 逐字对齐）。
// 后端已下发 statusText，这里只负责 tag 配色，不再维护文案表。
const ST_CLS = {
  WAIT_TRANSFER: 'tag-warn',
  TRANSFERING: 'tag-info',
  WAIT_CONFIRM: 'tag-warn',
  ARRIVED: 'tag-ok',
  RETRYING: 'tag-warn',
  MANUAL: 'tag-mute',
  EXPIRED: 'tag-mute'
}

// 状态筛选 chips（p17）。「待到账」= 在途组合（isPending 口径：不含转人工/已过期），
// 后端 /settlements?status= 只收单枚举名，组合由前端并发拉取后按时间归并。
const FILTERS = [
  { key: '', label: '全部' },
  { key: 'WAIT_CONFIRM', label: '待确认收款' },
  { key: 'WAIT_TRANSFER', label: '待转账' },
  { key: 'ARRIVED', label: '已到账' }
]

Page({
  data: {
    summary: null,
    auth: null,           // 收款授权状态（enabled 为 false 时不展示入口）
    list: [],
    filters: FILTERS,
    filterKey: '',
    merged: false,        // 「待到账」组合筛选时为 true（分页不可用，见 onReachBottom）
    cursor: '',
    hasMore: true,
    loading: true,
    error: false,
    guest: false    // 游客态：不请求鉴权接口（2026-10-27 三轮修复）
  },

  onShow() {
    this.refresh()
  },

  onUnload() { this._requestVersion = (this._requestVersion || 0) + 1 },

  /** 游客跳登录（登录成功回本页自动加载） */
  onLoginTap() {
    requireLogin(null)
  },

  /** 去授权：拉起微信免确认收款授权，成功后刷新状态 */
  async onAuthorizeTap() {
    if (app.globalData.demoMode) {
      wx.showToast({ title: '演示模式不申请收款授权', icon: 'none' })
      return
    }
    try {
      const authorized = await authorizeFromPage()
      if (authorized) {
        wx.showToast({ title: '收款授权已开启', icon: 'success' })
      } else {
        wx.showToast({ title: '授权未完成，可稍后重试', icon: 'none' })
      }
      fetchStatus().then(a => this.setData({ auth: a })).catch(() => {})
    } catch (e) {
      wx.showToast({ title: e.message || '授权失败，请重试', icon: 'none' })
    }
  },

  decorate(s) {
    return {
      ...s,
      amountText: fmt.money(s.amount),        // 到手（§10.1：金额+算式）
      feeText: fmt.money(s.platformFee),
      totalText: fmt.money(s.totalAmount),
      statusCls: ST_CLS[s.status] || 'tag-mute', // SettlementVO.Card.status 是字符串枚举
      timeText: fmt.timeHuman(s.createdAt)
    }
  },

  refresh() {
    const version = this._requestVersion = (this._requestVersion || 0) + 1
    // 游客守卫：无 token 不请求鉴权接口，否则 401 静默 doLogin 造孤儿 token
    if (!app.globalData.token) {
      this.setData({ guest: true, loading: false, error: false, list: [], summary: null, auth: null })
      return
    }
    this.setData({ guest: false, loading: true, error: false })
    const setCurrent = data => {
      if (this._requestVersion === version) this.setData(data)
    }
    // 汇总卡数据（Summary 契约），与列表并发拉取
    api.get('/settlements/summary').then(s => setCurrent({ summary: s })).catch(() => {})
    // 收款授权状态：未授权时提示「去授权」，成交后货款才能免确认到账
    fetchStatus().then(a => setCurrent({ auth: a })).catch(() => {})
    const { filterKey } = this.data
    // 「待到账」没有单一枚举 → 前端并发拉「待转账/转账中/重试中」归并（服务端 isPending 口径）
    if (filterKey === 'PENDING') {
      Promise.all([
        api.get('/settlements', { status: 'WAIT_TRANSFER' }),
        api.get('/settlements', { status: 'TRANSFERING' }),
        api.get('/settlements', { status: 'RETRYING' })
      ]).then(rs => {
        const all = rs.flatMap(r => r.list || [])
        all.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt))
        setCurrent({
          list: all.map(s => this.decorate(s)),
          merged: true, hasMore: false, cursor: '', loading: false
        })
      }).catch(() => setCurrent({ loading: false, error: true }))
      return
    }
    api.get('/settlements', filterKey ? { status: filterKey } : {}).then(data => {
      setCurrent({
        list: (data.list || []).map(s => this.decorate(s)),
        merged: false,
        cursor: data.nextCursor || '',
        hasMore: data.hasMore,
        loading: false
      })
    }).catch(() => setCurrent({ loading: false, error: true }))
  },

  /** 筛选切换：p17 chips。组合键 PENDING 见 refresh */
  onFilter(e) {
    const key = e.currentTarget.dataset.key
    if (key === this.data.filterKey) return
    this.setData({ filterKey: key })
    this.refresh()
  },

  onReachBottom() {
    const { guest, loading, error, hasMore, merged, cursor } = this.data
    if (guest || loading || error || !hasMore || merged || !cursor) return
    const version = this._requestVersion
    api.get('/settlements', { status: this.data.filterKey || undefined, cursor }).then(data => {
      if (this._requestVersion !== version) return
      this.setData({
        list: this.data.list.concat((data.list || []).map(s => this.decorate(s))),
        cursor: data.nextCursor || '',
        hasMore: data.hasMore
      })
    }).catch(() => {
      if (this._requestVersion === version) wx.showToast({ title: '加载更多结算记录失败', icon: 'none' })
    })
  },

  /** 确认收款（FR-411）：确认动作在微信侧完成，回小程序后 sync 同步状态。
   *  后端无 /confirm 端点（路由审计 2026-10-26），直接 sync——未到账返回 3302 前端保持处理中 */
  async onConfirm(e) {
    if (app.globalData.demoMode) {
      wx.showToast({ title: '演示模式不确认真实收款', icon: 'none' })
      return
    }
    const billNo = e.currentTarget.dataset.bill
    try {
      await api.post(`/settlements/${billNo}/sync`)
      wx.showToast({ title: '已同步', icon: 'success' })
      this.refresh()
      api.get('/settlements/summary').then(s => this.setData({ summary: s })).catch(() => {})
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  onSync(e) {
    const billNo = e.currentTarget.dataset.bill
    api.post(`/settlements/${billNo}/sync`).then(() => {
      wx.showToast({ title: '已更新', icon: 'none' })
      this.refresh()
    }).catch(err => wx.showToast({ title: err.message || '同步失败', icon: 'none' }))
  },

  /** 待确认收款的笔数（Summary.waitConfirmCount）——点切到「待确认收款」筛选 */
  goWaitConfirm() {
    this.setData({ filterKey: 'WAIT_CONFIRM' })
    this.refresh()
  }
})
