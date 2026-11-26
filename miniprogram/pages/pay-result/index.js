/**
 * P07 / P07b 支付结果页
 *
 * 依赖的服务端契约（server OrderController）：
 *  - GET  /orders/{orderNo}/pay-status → { paid, tradeStatus, payTime }
 *  - GET  /orders/{orderNo}            → Detail（product / amounts / counterparty / countdown…）
 *  - POST /orders/{orderNo}/prepay     → { payParams, payExpireInSec }
 *
 * ⚠️ pay-status **不返回订单对象**，所以商品名 / 卖家 / 金额必须单独拉一次详情；
 * 不能像旧实现那样直接读 `d.order`（恒为 undefined）。
 */
const { api, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')

/**
 * 轮询节奏（**降频不停**，避免「刚付完钱却被判成取消」）：
 *   0–30s   每 3s  → 覆盖微信回调的正常时延
 *   30–60s  每 10s → 回调慢 / 弱网
 *   >60s    每 30s → 只降频不停止；同时把文案切成「确认中，请稍后查看」
 */
const FAST_MS = 3000
const SLOW_MS = 10000
const IDLE_MS = 30000
const FAST_WINDOW = 30000
const SLOW_WINDOW = 60000

Page({
  data: {
    orderNo: '',
    entryStatus: '',      // SUCCESS / FAIL（入口参数，仅作初判）
    payStatus: 'PAYING',  // PAYING / SUCCESS / FAIL
    failReason: '',       // CANCELED（入口 FAIL）/ CLOSED（服务端已关闭）
    confirming: false,    // 长等待：文案切成「确认中，稍后查看」
    order: null,          // { orderNo, title, cover, totalText, counterpartyText }
    remainText: '',
    remindOn: false       // D6：提醒开关真实态（订阅消息授权后置 true，本地留存）
  },

  /** D6：开启提醒 = 拉起微信订阅消息一次性授权；同意即视为开启（模板 ID 占位待 T1 替换） */
  onRemind() {
    if (getApp().globalData.demoMode) {
      wx.showToast({ title: '演示模式不申请微信授权', icon: 'none' })
      return
    }
    if (this.data.remindOn) {
      wx.showToast({ title: '已开启，通知随订单状态推送', icon: 'none' })
      return
    }
    const TEMPLATE_ID = require('../../utils/config').SUBSCRIBE_TMPL_PRICE_DROP
    wx.requestSubscribeMessage({
      tmplIds: [TEMPLATE_ID],
      complete: r => {
        // 无论授权结果如何都记状态：拒绝则下次还能点
        const accepted = r && r[TEMPLATE_ID] === 'accept'
        this.setData({ remindOn: accepted })
        try { wx.setStorageSync('mk_pay_remind', accepted ? '1' : '') } catch (err) {}
        wx.showToast({ title: accepted ? '已开启提醒' : '未授权，可稍后在提醒设置开启', icon: 'none' })
      }
    })
  },

  onLoad(options) {
    // ⚠️ 入口兼容：order-confirm 跳的是 `${resolvePayRoute(no)}?status=FAIL`，
    // 而 resolvePayRoute 已经带了 `?orderNo=`，于是真机拿到 `...?orderNo=X?status=FAIL`，
    // orderNo 会被污染成 "X?status=FAIL"。这里净化一次，两种拼法都能取到正确值。
    const raw = options.orderNo || ''
    const seg = raw.split('?')
    const matched = /status=([A-Za-z]+)/.exec(seg[1] || '')
    const entryStatus = options.status || (matched ? matched[1] : '')
    this.setData({
      orderNo: seg[0],
      entryStatus,
      // 只有入口明确 FAIL（用户在微信支付页点了取消）才进失败态；
      // 入口 SUCCESS 一律先停在「确认中」，由 pay-status 决定最终结果。
      payStatus: entryStatus === 'FAIL' ? 'FAIL' : 'PAYING',
      failReason: entryStatus === 'FAIL' ? 'CANCELED' : ''
    })
  },

  onShow() {
    this._inactive = false
    this.loadDetail()
    this.startPoll()
  },

  onHide() { this._inactive = true; this.clearTimers() },

  onUnload() { this._inactive = true; this.clearTimers() },

  clearTimers() {
    if (this._pollTimer) {
      clearTimeout(this._pollTimer)
      this._pollTimer = null
    }
    if (this._remainTimer) {
      clearInterval(this._remainTimer)
      this._remainTimer = null
    }
  },

  /**
   * 轮询支付结果。
   *
   * 判定规则（钱的事宁可多等，不可误判）：
   *  - paid === true                → SUCCESS（唯一成功信号）
   *  - tradeStatus === 'CANCELED'   → FAIL/CLOSED（服务端明确已关单）
   *  - 入口 status=FAIL             → FAIL/CANCELED（用户自己取消，文案才敢说「你取消了付款」）
   *  - 其余（含入口 SUCCESS）       → 一直停在 PAYING，只降频、**绝不自动翻失败**
   * 旧实现「6 秒没查到 paid 就判失败并停止轮询」会把刚付完钱的用户判成取消，已废弃。
   */
  startPoll() {
    this.clearTimers()
    if (!this.data.orderNo) return
    this._pollStart = Date.now()
    this.checkPayStatus()
  },

  scheduleNext() {
    // 页面已隐藏/销毁：在途请求的 .then 不能再把定时器挂回去（否则销毁后仍在轮询并 setData）
    if (this._inactive) return
    const elapsed = Date.now() - this._pollStart
    let delay = FAST_MS
    if (elapsed >= SLOW_WINDOW) {
      delay = IDLE_MS
      // 长等待：把文案切成「确认中，稍后查看」，但不停止轮询
      if (!this.data.confirming) this.setData({ confirming: true })
    } else if (elapsed >= FAST_WINDOW) {
      delay = SLOW_MS
    }
    this._pollTimer = setTimeout(() => this.checkPayStatus(), delay)
  },

  checkPayStatus() {
    api.get(`/orders/${this.data.orderNo}/pay-status`).then(d => {
      if (d && d.paid) {
        this.setData({ payStatus: 'SUCCESS', confirming: false, failReason: '' })
        this.clearTimers()
        return
      }
      // 服务端明确关单（超时未支付 / 已取消）：这才是真失败
      if (d && d.tradeStatus === 'CANCELED') {
        this.setData({ payStatus: 'FAIL', failReason: 'CLOSED', remainText: '', confirming: false })
        this.clearTimers()
        return
      }
      // 已进入退款流程的订单同样不可能再有「支付成功」，否则会永久停在「确认中」
      if (d && (d.tradeStatus === 'REFUNDING' || d.tradeStatus === 'REFUNDED')) {
        this.setData({ payStatus: 'FAIL', failReason: 'REFUNDED', remainText: '', confirming: false })
        this.clearTimers()
        return
      }
      // 未支付：继续降频轮询（入口 FAIL 时页面仍停在未完成态，paid 一到就自愈）
      this.scheduleNext()
    }).catch(() => {
      // 查询失败（网络抖动）不改变状态，按节奏重试
      this.scheduleNext()
    })
  },

  /** 拉订单详情：成功态凭证 + 未完成态商品摘要 + 倒计时基准 */
  loadDetail() {
    if (!this.data.orderNo) return
    api.get(`/orders/${this.data.orderNo}`).then(d => {
      const amounts = d.amounts || {}
      const product = d.product || {}
      const party = d.counterparty || {}
      this.setData({
        order: {
          orderNo: d.orderNo || this.data.orderNo,
          title: product.title || '商品信息加载中',
          cover: imgUrl(product.cover || ''),
          totalText: fmt.money(amounts.totalAmount),
          // 设计稿「卖家 黄同学 · 9 号楼」= 昵称 + 面交地点；缺失时退回「同学」
          counterpartyText: [party.nickname, d.meetPlace].filter(Boolean).join(' · ') || '同学'
        }
      })
      // 待支付倒计时：以服务端 remainSec 为基准跳秒，不用本地时钟算差值（手机时间可改）
      if (d.countdown && d.countdown.field === 'payExpire' && d.countdown.remainSec > 0) {
        this.startRemain(d.countdown.remainSec * 1000)
      }
      // 订单已经关了（超时未支付）/ 已进退款：不必等轮询，且属于真失败
      if (d.tradeStatus === 'CANCELED') {
        this.setData({ payStatus: 'FAIL', failReason: 'CLOSED', remainText: '', confirming: false })
        this.clearTimers()
      } else if (d.tradeStatus === 'REFUNDING' || d.tradeStatus === 'REFUNDED') {
        this.setData({ payStatus: 'FAIL', failReason: 'REFUNDED', remainText: '', confirming: false })
        this.clearTimers()
      }
    }).catch(() => {
      // 详情失败不影响支付结果判定，页面用静态文案兜底
    })
  },

  startRemain(ms) {
    if (this._remainTimer) return
    this._expire = Date.now() + ms
    const tick = () => {
      const left = this._expire - Date.now()
      if (left <= 0) {
        // 倒计时结束：pill 收掉，避免出现「剩余 已超时自动关闭」
        this.setData({ remainText: '' })
        clearInterval(this._remainTimer)
        this._remainTimer = null
        return
      }
      this.setData({ remainText: fmt.remainHuman(left) })
    }
    tick()
    this._remainTimer = setInterval(tick, 1000)
  },

  /** 重新支付（P07b）：POST prepay → 重新唤起微信支付 */
  async retryPay() {
    if (getApp().globalData.demoMode) {
      wx.showToast({ title: '演示模式不发起真实支付', icon: 'none' })
      return
    }
    if (this._paying) return
    this._paying = true
    try {
      const d = await api.post(`/orders/${this.data.orderNo}/prepay`)
      if (!d || !d.payParams) {
        wx.showToast({ title: (d && d.payParamsError) || '暂时无法发起支付', icon: 'none' })
        return
      }
      wx.requestPayment({
        ...d.payParams,
        success: () => {
          this.setData({ payStatus: 'SUCCESS', confirming: false, failReason: '' })
          this.clearTimers()
          this.loadDetail()
        },
        fail: () => {
          this.setData({ payStatus: 'FAIL', failReason: 'CANCELED' })
        }
      })
    } catch (e) {
      wx.showToast({ title: e.message || '重新支付失败', icon: 'none' })
    } finally {
      this._paying = false
    }
  },

  goOrder() {
    wx.redirectTo({ url: route.resolveOrderDetailRoute(this.data.orderNo, 'BUYER') })
  },

  goHome() {
    wx.switchTab({ url: '/pages/home/index' })
  }
})
