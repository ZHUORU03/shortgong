/**
 * P08 我的订单
 *
 * 服务端契约（OrderController / OrderVO.ListItem）：
 *   GET /orders?role=BUY|SELL&status=WAIT_PAY|WAIT_DELIVER|WAIT_CONFIRM|FINISHED|REFUNDING
 *   → { list: [{ orderNo, productId, title, cover, totalAmount, tradeStatus, statusText,
 *                counterparty:{nickname,avatar}, createdAt,
 *                countdown:{field:'payExpire'|'autoConfirm', remainSec}|null,
 *                primaryAction:{action,text} }], nextCursor, hasMore }
 *   POST /orders/{no}/cancel | /confirm | /prepay
 *
 * ⚠️ 两个旧实现的坑，这里一并修正：
 *  1. status 过滤参数是**枚举名**（WAIT_PAY…），不是 0~6 的数字；
 *  2. tradeStatus 也是枚举名字符串，不是数字 —— 旧代码用数字 key 查表导致状态文案恒为空。
 */
const { api, requireLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const app = getApp()

/** 状态标签配色 */
const STATUS_TAG = {
  WAIT_PAY: 'tag-warn',
  WAIT_DELIVER: 'tag-info',
  WAIT_CONFIRM: 'tag-primary',
  REFUNDING: 'tag-info',
  FINISHED: 'tag-mute',
  CANCELED: 'tag-mute',
  REFUNDED: 'tag-mute'
}

/** 副文案第一行尾巴（设计稿 p08 的「· 已通知卖家」这类） */
const SUB_TAIL = {
  WAIT_PAY: '',
  WAIT_DELIVER: '已通知卖家',
  WAIT_CONFIRM: '已上传交付凭证',
  REFUNDING: '退款处理中',
  CANCELED: '订单已取消',
  FINISHED: '',
  REFUNDED: '已退款'
}

/** 副文案第二行（设计稿里只有这两种状态有两行） */
const SUB_LINE2 = {
  WAIT_DELIVER: '卖家 24 小时内未交付，可申请退款',
  REFUNDING: '预计 1–3 个工作日到账'
}

/**
 * 卡脚操作按钮。设计稿只给了买家态；卖家列表页无设计稿，
 * 这里按后端 actionsOf 的语义做最小映射（PAY/CANCEL/CONFIRM/PROOF/VIEW_CONTACT）。
 */
function actionsOf(status, role) {
  const isSeller = role === 'SELL'
  switch (status) {
    case 'WAIT_PAY':
      return isSeller
        ? [{ act: 'detail', label: '查看详情', variant: 'ghost' }]
        : [
          { act: 'cancel', label: '取消订单', variant: 'ghost' },
          { act: 'pay', label: '去支付', variant: '' }
        ]
    case 'WAIT_DELIVER':
      return isSeller
        ? [
          { act: 'contact', label: '联系买家', variant: 'ghost' },
          { act: 'proof', label: '上传凭证', variant: '' }
        ]
        : [
          { act: 'contact', label: '联系卖家', variant: 'ghost' },
          { act: 'detail', label: '查看详情', variant: 'ghost-green' }
        ]
    case 'WAIT_CONFIRM':
      return isSeller
        ? [{ act: 'detail', label: '查看详情', variant: 'ghost' }]
        : [{ act: 'confirm', label: '确认收货', variant: '' }]
    case 'REFUNDING':
      return [{ act: 'detail', label: '退款详情', variant: 'ghost' }]
    case 'FINISHED':
      return isSeller
        ? [{ act: 'detail', label: '查看详情', variant: 'ghost' }]
        : [
          { act: 'same', label: '找同款', variant: 'ghost' },
          { act: 'detail', label: '查看详情', variant: 'ghost' }
        ]
    default:
      return [{ act: 'detail', label: '查看详情', variant: 'ghost' }]
  }
}

Page({
  data: {
    role: 'BUY',        // BUY / SELL
    status: '',
    statusTabs: [
      { value: '', label: '全部' },
      { value: 'WAIT_PAY', label: '待付款' },
      { value: 'WAIT_DELIVER', label: '待交付' },
      { value: 'WAIT_CONFIRM', label: '待确认' },
      { value: 'FINISHED', label: '已完成' },
      { value: 'REFUNDING', label: '退款' }
    ],
    list: [],
    cursor: '',
    hasMore: true,
    loading: true,
    error: false,
    guest: false    // 游客态：不请求鉴权接口（2026-10-27 三轮修复）
  },

  onLoad(options) {
    if (options.role) this.setData({ role: options.role === 'SELL' ? 'SELL' : 'BUY' })
  },

  onShow() { this.refresh() },

  onHide() { this.stopTick() },

  onUnload() { this.stopTick() },

  /** 游客跳登录（登录成功回本页自动加载） */
  onLoginTap() {
    requireLogin(null)
  },

  refresh() {
    // 游客守卫：无 token 不请求鉴权接口，否则 401 静默 doLogin 造孤儿 token
    if (!app.globalData.token) {
      this.setData({ loading: false, guest: true, list: [] })
      return
    }
    this.setData({ guest: false })
    // 已有内容时静默刷新（不闪骨架、不把列表换成错误页）
    this.setData({ loading: !this.data.list.length, error: false })
    api.get('/orders', { role: this.data.role, status: this.data.status }).then(data => {
      const list = (data.list || []).map(o => this.decorate(o))
      this.setData({
        list,
        cursor: data.nextCursor || '',
        hasMore: !!data.hasMore,
        loading: false,
        error: false
      })
      this.startTick()
    }).catch(() => {
      // 首屏失败 → 错误态（可重试）；已有内容 → 保持原样，绝不当成「没有订单」
      this.setData({ loading: false, error: !this.data.list.length })
    })
  },

  /** 错误态重试 */
  retry() {
    this.setData({ error: false, loading: true })
    this.refresh()
  },

  /** 服务端字段 → 视图字段（金额一律走 fmt，时间一律人话） */
  decorate(o) {
    const status = o.tradeStatus || ''
    const party = o.counterparty || {}
    const timeText = fmt.timeHuman(o.createdAt)
    const tail = status === 'FINISHED' ? `${timeText}完成` : (SUB_TAIL[status] || '')
    const line1 = [party.nickname, tail].filter(Boolean).join(' · ')
    const isMute = status === 'REFUNDING' || status === 'FINISHED' ||
      status === 'CANCELED' || status === 'REFUNDED'

    // 倒计时：payExpire 走 warn「超时自动关闭」；autoConfirm 走 sub「自动确认收货」
    const cd = o.countdown
    let expireAt = 0
    let tipText = ''
    let tipClass = ''
    let tipPrefix = ''
    let tipSuffix = ''
    if (cd && cd.remainSec > 0) {
      expireAt = Date.now() + cd.remainSec * 1000
      if (cd.field === 'payExpire') {
        tipPrefix = '剩余 '
        tipSuffix = '，超时自动关闭'
      } else {
        tipPrefix = '剩 '
        tipSuffix = ' 自动确认收货'
        tipClass = 'sub-tip'
      }
      tipText = tipPrefix + fmt.remainHuman(cd.remainSec * 1000) + tipSuffix
    }

    return {
      orderNo: o.orderNo,
      title: o.title || '',
      // 相对路径 → 完整 URL（U01 契约）
      cover: imgUrl(o.cover || ''),
      totalText: fmt.money(o.totalAmount),
      statusText: o.statusText || '',
      tagType: STATUS_TAG[status] || 'tag-mute',
      subText: line1 || '同学',
      subText2: SUB_LINE2[status] || '',
      tipText,
      tipClass,
      tipPrefix,
      tipSuffix,
      expireAt,
      priceMute: isMute,
      actions: actionsOf(status, this.data.role)
    }
  },

  /** 倒计时逐秒推进：按 setData 路径只更新提示文案，不重建列表 */
  startTick() {
    this.stopTick()
    if (!this.data.list.some(it => it.expireAt > 0)) return
    this._tick = setInterval(() => {
      const patch = {}
      this.data.list.forEach((it, i) => {
        if (!it.expireAt) return
        const left = it.expireAt - Date.now()
        if (left <= 0) {
          patch[`list[${i}].expireAt`] = 0
          patch[`list[${i}].tipText`] = ''
          return
        }
        const text = it.tipPrefix + fmt.remainHuman(left) + it.tipSuffix
        if (text !== it.tipText) patch[`list[${i}].tipText`] = text
      })
      if (Object.keys(patch).length) this.setData(patch)
    }, 1000)
  },

  stopTick() {
    if (this._tick) {
      clearInterval(this._tick)
      this._tick = null
    }
  },

  onRole(e) {
    const role = e.currentTarget.dataset.role
    if (role === this.data.role) return
    this.setData({ role, status: '' })
    this.refresh()
  },

  onStatus(e) {
    const next = e.currentTarget.dataset.status || ''
    // 再点一次当前项 = 取消筛选
    this.setData({ status: next === this.data.status ? '' : next })
    this.refresh()
  },

  onReachBottom() {
    if (!this.data.hasMore || !this.data.cursor) return
    api.get('/orders', { role: this.data.role, status: this.data.status, cursor: this.data.cursor })
      .then(data => {
        this.setData({
          list: this.data.list.concat((data.list || []).map(o => this.decorate(o))),
          cursor: data.nextCursor || '',
          hasMore: !!data.hasMore
        })
        this.startTick()
      })
      .catch(() => {
        // 翻页失败保持现状，用户可再次上拉
      })
  },

  /** 卡脚操作（catchtap：阻止冒泡到整卡的 goDetail） */
  async onAction(e) {
    const { act, no, title } = e.currentTarget.dataset
    if (!act || !no) return
    if (act === 'detail') return this.openDetail(no)
    if (act === 'contact') return this.openDetail(no)
    if (act === 'same') {
      return wx.navigateTo({ url: `/pages/search/index?kw=${encodeURIComponent(title || '')}` })
    }
    if (act === 'proof') {
      return wx.navigateTo({ url: `${route.ROUTES.uploadProof}?orderNo=${no}` })
    }
    if (act === 'pay') return this.payOrder(no)
    if (act === 'cancel') return this.cancelOrder(no, title)
    if (act === 'confirm') return this.confirmOrder(no, title)
  },

  openDetail(orderNo) {
    wx.navigateTo({ url: route.resolveOrderDetailRoute(orderNo, this.data.role === 'SELL' ? 'SELLER' : 'BUYER') })
  },

  /** 去支付：prepay → 拉起微信支付 → 刷新列表 */
  async payOrder(orderNo) {
    if (app.globalData.demoMode) {
      wx.showToast({ title: '演示模式不发起真实支付', icon: 'none' })
      return
    }
    if (this._paying) return
    this._paying = true
    try {
      const d = await api.post(`/orders/${orderNo}/prepay`)
      if (!d || !d.payParams) {
        wx.showToast({ title: (d && d.payParamsError) || '暂时无法发起支付', icon: 'none' })
        return
      }
      wx.requestPayment({
        ...d.payParams,
        success: () => {
          wx.showToast({ title: '支付成功', icon: 'success' })
          this.refresh()
        },
        fail: () => wx.showToast({ title: '支付未完成', icon: 'none' })
      })
    } catch (err) {
      wx.showToast({ title: err.message || '支付失败', icon: 'none' })
    } finally {
      this._paying = false
    }
  },

  async cancelOrder(orderNo, title) {
    const go = await new Promise(r => wx.showModal({
      title: '取消订单',
      content: `取消「${title || '这笔订单'}」？待付款订单取消后商品会重新上架。`,
      confirmText: '取消订单',
      cancelText: '我再想想',
      success: res => r(res.confirm)
    }))
    if (!go) return
    try {
      await api.post(`/orders/${orderNo}/cancel`)
      wx.showToast({ title: '已取消', icon: 'success' })
      this.refresh()
    } catch (err) {
      wx.showToast({ title: err.message || '取消失败', icon: 'none' })
    }
  },

  async confirmOrder(orderNo, title) {
    const go = await new Promise(r => wx.showModal({
      title: '确认收货',
      content: `确认已收到「${title || '这件商品'}」？确认后货款立即结算给卖家，不可撤销。`,
      confirmText: '确认收货',
      cancelText: '再想想',
      success: res => r(res.confirm)
    }))
    if (!go) return
    try {
      // confirmed=true 是 O10 契约硬性要求（缺失/false 一律 1001）：
      // 走到这里说明上面的弹窗用户已确认
      await api.post(`/orders/${orderNo}/confirm`, { confirmed: true })
      wx.showToast({ title: '已确认收货', icon: 'success' })
      this.refresh()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  goDetail(e) {
    this.openDetail(e.currentTarget.dataset.orderNo)
  },

  goHome() {
    // 卖出视角的「去发布」直接进发布 tab
    wx.switchTab({ url: this.data.role === 'SELL' ? '/pages/publish/index' : '/pages/home/index' })
  }
})
