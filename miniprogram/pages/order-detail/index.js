/**
 * 订单详情（P09 买家 / P10 卖家）
 *
 * 服务端契约（OrderVO.Detail）：
 *   { orderNo, role:BUY|SELL, tradeStatus:'WAIT_PAY'…, statusText,
 *     product:{id,title,cover,condLevel,condText},
 *     amounts:{totalAmount,platformFee,settleAmount,feeVisible,feeBearer},
 *     contact:{name,phone(已脱敏),phoneTail}, counterparty:{nickname,avatar},
 *     deliveryType:'MEET'|'PICKUP', meetPlace, remark,
 *     proof:{images:[],deliverAt}, timeline:[], countdown:{field,remainSec,deadline},
 *     actions:['PAY'|'CANCEL'|'VIEW_CONTACT'|'UPLOAD_PROOF'|'CONFIRM'|'APPLY_REFUND'|'VIEW_REFUND'|'HANDLE_REFUND'],
 *     refund:{refundNo,status,statusText,amount,createdAt}, settlement:{…}, createdAt }
 *
 * ⚠️ 旧实现按「扁平字段 + 数字状态」取值（o.totalAmount / o.productTitle / tradeStatus === 0），
 * 而接口返回的是**嵌套结构 + 枚举名字符串**，导致状态文案、价格、凭证全是空的。本批一并修正，
 * 否则 P10 的收款卡没有数据可渲染。
 */
const { api, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')

/** ProductEnums.Delivery 的中文口径 */
const DELIVERY_TEXT = {
  MEET: '面交',
  PICKUP: '校内自提'
}

/**
 * flow 四步进度条（p09/p10 .flow）：已下单 → 已支付 → 已交付 → 已完成。
 * 数据源是 tradeStatus 枚举名（前端已有口径），无需后端新字段。
 * 取消/退款态返回空数组（wxml wx:if 隐藏——取消的订单画进度条只会误导）。
 */
function buildFlowSteps(status) {
  const STEPS = ['已下单', '已支付', '已交付', '已完成']
  const PROGRESS = {
    WAIT_PAY: 0,      // 亮「已下单」（cur）
    WAIT_DELIVER: 2,  // 亮到「已支付」
    WAIT_CONFIRM: 3,  // 亮到「已交付」
    FINISHED: 4       // 全亮
  }
  const done = PROGRESS[status]
  if (done === undefined) return []   // CANCELED / REFUNDED / REFUNDING 不画
  return STEPS.map((label, i) => ({
    label,
    done: i < done,
    cur: done === 0 ? i === 0 : i === done - 1
  }))
}

Page({
  data: {
    orderNo: '',
    role: 'BUYER',
    o: null,
    remainText: '',
    loading: true,
    error: false
  },

  onLoad(options) {
    this.setData({
      orderNo: options.orderNo || '',
      role: options.role === 'SELLER' ? 'SELLER' : 'BUYER'
    })
  },

  onShow() { this.load() },

  onHide() { this.stopRemain() },

  onUnload() { this.stopRemain() },

  stopRemain() {
    if (this._timer) {
      clearInterval(this._timer)
      this._timer = null
    }
  },

  load() {
    this.setData({ loading: !this.data.o, error: false })
    api.get(`/orders/${this.data.orderNo}`).then(d => {
      const amounts = d.amounts || {}
      const product = d.product || {}
      const contact = d.contact || {}
      const party = d.counterparty || {}
      const proof = d.proof || {}
      const refund = d.refund || {}
      const status = d.tradeStatus || ''
      const hasSettle = amounts.settleAmount !== null && amounts.settleAmount !== undefined
      const hasRefundAmount = refund.amount !== null && refund.amount !== undefined
      // 服务端返回的 role 更权威（BUY/SELL），映射成页面用的 BUYER/SELLER
      const role = d.role === 'SELL' ? 'SELLER' : 'BUYER'
      // 收款卡只在「钱确实会到卖家手上」的状态出现：
      //   WAIT_CONFIRM（买家确认后结算）/ FINISHED（已结算）；
      //   WAIT_PAY / WAIT_DELIVER 还没到确认环节，CANCELED / REFUNDING / REFUNDED 这笔钱不会到账。
      const moneyStatus = status === 'WAIT_CONFIRM' || status === 'FINISHED'
      const showMoney = role === 'SELLER' && hasSettle && moneyStatus

      this.setData({
        role,
        o: {
          orderNo: d.orderNo || this.data.orderNo,
          tradeStatus: status,
          statusText: d.statusText || '',
          productTitle: product.title || '',
          cover: imgUrl(product.cover || ''),
          condText: product.condText || '',
          totalText: fmt.money(amounts.totalAmount),
          feeText: fmt.money(amounts.platformFee),
          feeVisible: amounts.feeVisible === true,
          settleText: hasSettle ? fmt.money(amounts.settleAmount) : '',
          refundNo: refund.refundNo || '',
          refundText: hasRefundAmount ? fmt.money(refund.amount) : '',
          refundStatusText: refund.statusText || '',
          deliveryTypeText: DELIVERY_TEXT[d.deliveryType] || '',
          meetPlace: d.meetPlace || '',
          remark: d.remark || '',
          // 凭证是相对路径数组（/mk/upload/...），逐张补全域名
          proofImages: (proof.images || []).map(imgUrl),
          deliverAtText: proof.deliverAt ? fmt.timeHuman(proof.deliverAt) : '',
          peerName: contact.name || party.nickname || '',
          // 详情接口给的就是脱敏号（138****8000），不要再 maskPhone 二次处理
          peerPhone: contact.phone || '',
          phoneMasked: contact.phone || (contact.phoneTail ? '**** ' + contact.phoneTail : ''),
          // 有名字或号码尾号就展示联系卡：卖家交付前也需要联系买家
          hasContact: !!(contact.phone || contact.phoneTail || contact.name),
          createdAt: d.createdAt || '',
          // 与 my-orders 统一：一律人话（契约 §10.5），不渲染裸时间戳
          createdAtText: fmt.timeHuman(d.createdAt),
          showMoney,
          moneyLabel: status === 'FINISHED' ? '本单应结算' : '买家确认后你将收到',
          moneyNote: status === 'FINISHED'
            ? `商品金额 ¥${fmt.money(amounts.totalAmount)} − 平台服务费 ¥${fmt.money(amounts.platformFee)}。到账情况可在「历史结算」查看。`
            : `商品金额 ¥${fmt.money(amounts.totalAmount)} − 平台服务费 ¥${fmt.money(amounts.platformFee)}。确认收货后，可在「历史结算」查看到账进度。`,
          actions: d.actions || [],
          // 风险告知卡开关：买家侧 + 后端允许确认收货时才显示（预计算，wxml 不跑方法）
          canConfirm: (d.actions || []).indexOf('CONFIRM') >= 0,
          // flow 四步进度条（p09/p10）：本地枚举映射，终态全亮、取消/退款态隐藏
          flowSteps: buildFlowSteps(status)
        },
        loading: false,
        error: false
      })
      this.startRemain(d)
    }).catch(e => {
      // 失败不能只剩一个 toast：给可重试的错误态（p24 §3）
      this.setData({ loading: false, error: true })
      if (e && e.message) wx.showToast({ title: e.message, icon: 'none' })
    })
  },

  /** 错误态重试 */
  retry() {
    this.setData({ error: false, loading: true })
    this.load()
  },

  /** 倒计时（契约 §10.5）：以服务端 remainSec 为基准跳秒，不用本地时钟算差值 */
  startRemain(d) {
    this.stopRemain()
    const cd = d && d.countdown
    if (!cd || !cd.remainSec || cd.remainSec <= 0) {
      this.setData({ remainText: '' })
      return
    }
    this._expire = Date.now() + cd.remainSec * 1000
    this._reloaded = false
    const tick = () => {
      const left = this._expire - Date.now()
      if (left <= 0) {
        this.stopRemain()
        this.setData({ remainText: '' })
        // 到点后刷新一次拿服务端的新状态，避免死循环只刷一次
        if (!this._reloaded) {
          this._reloaded = true
          this.load()
        }
        return
      }
      this.setData({ remainText: fmt.remainHuman(left) })
    }
    tick()
    this._timer = setInterval(tick, 1000)
  },

  /** actions 由后端 TradeEnums.actionsOf(status, role) 下发，前端只渲染 */
  async onAction(e) {
    const action = e.currentTarget.dataset.action
    const o = this.data.o
    const confirms = {
      cancel: {
        title: '取消订单',
        msg: `取消「${o.productTitle}」的订单？待付款订单取消后商品回货架。`
      },
      confirm: {
        title: '确认收货',
        msg: `确认收到「${o.productTitle}」？确认后货款立即结算给卖家，不可撤销。`
      }
    }
    if (confirms[action]) {
      const go = await new Promise(r => wx.showModal({
        title: confirms[action].title,
        content: confirms[action].msg,
        confirmText: confirms[action].title,
        cancelText: '我再想想',
        success: res => r(res.confirm)
      }))
      if (!go) return
    }
    try {
      // confirmed=true 是 O10 契约硬性要求（缺失/false 一律 1001）：
      // 走到这里说明上面的弹窗用户已确认，语义就是「我确认收货」
      await api.post(`/orders/${this.data.orderNo}/${action}`,
        action === 'confirm' ? { confirmed: true } : undefined)
      wx.showToast({ title: '已操作', icon: 'success' })
      this.load()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  /** 查看联系方式（O07：返回完整号码 + 每次调用留痕） */
  async onViewContact() {
    if (getApp().globalData.demoMode) {
      wx.showToast({ title: '演示模式不拨打电话', icon: 'none' })
      return
    }
    try {
      const d = await api.post(`/orders/${this.data.orderNo}/view-contact`)
      const phone = (d && d.phone) || ''
      if (!phone) {
        wx.showToast({ title: '暂无联系方式', icon: 'none' })
        return
      }
      wx.showModal({
        title: (d && d.name) || '对方联系方式',
        content: phone,
        confirmText: '拨打电话',
        cancelText: '关闭',
        success: res => {
          if (res.confirm) wx.makePhoneCall({ phoneNumber: phone })
        }
      })
    } catch (err) {
      wx.showToast({ title: err.message || '获取失败', icon: 'none' })
    }
  },

  /** 查看退款：接口只给退款摘要，没有独立退款详情页，用弹层承载 */
  onViewRefund() {
    const o = this.data.o
    const lines = [
      o.refundNo ? `退款单号 ${o.refundNo}` : '',
      o.refundText ? `退款金额 ¥${o.refundText}` : '',
      o.refundStatusText ? `状态 ${o.refundStatusText}` : ''
    ].filter(Boolean)
    wx.showModal({
      title: '退款信息',
      content: lines.join('\n') || '退款正在处理中，请稍后刷新',
      showCancel: false,
      confirmText: '知道了'
    })
  },

  /** 卖家处理退款：同意 / 拒绝（转仲裁） */
  onHandleRefund() {
    wx.showActionSheet({
      itemList: ['同意退款', '拒绝退款（转仲裁）'],
      success: res => {
        if (res.tapIndex === 0) this.onAgreeRefund()
        else this.onRejectRefund()
      }
    })
  },

  goPay() {
    wx.navigateTo({ url: route.resolvePayRoute(this.data.orderNo) })
  },

  goProof() {
    wx.navigateTo({ url: `${route.ROUTES.uploadProof}?orderNo=${this.data.orderNo}` })
  },

  goRefund() {
    wx.navigateTo({ url: `${route.ROUTES.refundApply}?orderNo=${this.data.orderNo}` })
  },

  async onAgreeRefund() {
    const o = this.data.o
    const go = await new Promise(r => wx.showModal({
      title: '同意退款',
      content: `同意买家的退款申请？¥${o.refundText || '0.00'} 将原路退回，不可撤回。`,
      confirmText: '同意退款',
      cancelText: '再想想',
      success: res => r(res.confirm)
    }))
    if (!go) return
    try {
      await api.post(`/refunds/${o.refundNo}/agree`)
      wx.showToast({ title: '已同意', icon: 'success' })
      this.load()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  /**
   * 拒绝退款（转仲裁）。
   * 后端 `RefundRequest.Reject.rejectReason` 是 @NotBlank，**必须带理由**，
   * 旧实现不带 body 必然 400，用户点了像没反应。
   */
  async onRejectRefund() {
    const o = this.data.o
    if (!o.refundNo) {
      wx.showToast({ title: '暂无退款单可处理', icon: 'none' })
      return
    }
    // 用户取消 / 直接关掉：静默返回，不提示必填
    const picked = await new Promise(r => wx.showModal({
      title: '拒绝退款',
      content: '请填写拒绝理由（会展示给买家，并转客服仲裁）',
      editable: true,
      placeholderText: '例：已当面交付，买家已确认收货',
      confirmText: '提交',
      cancelText: '取消',
      success: res => r(res.confirm ? { ok: true, text: (res.content || '').trim() } : { ok: false, text: '' }),
      fail: () => r({ ok: false, text: '' })
    }))
    if (!picked.ok) return
    const reason = picked.text
    if (!reason) {
      // 点了提交但没填：后端 @NotBlank 会 400，这里先拦下
      wx.showToast({ title: '请填写拒绝理由', icon: 'none' })
      return
    }
    if (reason.length > 300) {
      wx.showToast({ title: '理由不能超过 300 字', icon: 'none' })
      return
    }
    try {
      await api.post(`/refunds/${o.refundNo}/reject`, { rejectReason: reason })
      wx.showToast({ title: '已转仲裁', icon: 'success' })
      this.load()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  }
})
