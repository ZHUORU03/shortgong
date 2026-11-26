const { api, requireLogin, upload, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')

// 原因文案与后端 ReasonType 枚举的 text 逐字对齐（RefundService.ReasonType），
// 提交时传枚举名字符串（parse 按 valueOf 解析，传数字 1001）
const REASONS = [
  { key: 'NOT_DELIVERED', name: '卖家未交付' },
  { key: 'MISMATCH', name: '与描述不符' },
  { key: 'DAMAGED', name: '商品损坏' },
  { key: 'OTHER', name: '其他' }
]

Page({
  data: {
    orderNo: '',
    o: null,
    reasons: REASONS,
    reasonKey: REASONS[0].key,   // 首项默认选中（审查 §6 P12）
    reasonText: '',
    images: [],
    submitting: false,
    loading: true
  },

  onLoad(options) {
    this.setData({ orderNo: options.orderNo || '' })
  },

  onShow() { this.load() },

  load() {
    this.setData({ loading: true })
    // OrderVO.Detail 契约：商品在 o.product（title/cover），金额在 o.amounts.totalAmount
    api.get(`/orders/${this.data.orderNo}`).then(o => {
      this.setData({
        o: {
          ...o,
          cover: imgUrl(o.product && o.product.cover),
          productTitle: o.product && o.product.title,
          refundText: fmt2(o.amounts && o.amounts.totalAmount)
        },
        loading: false
      })
    }).catch(e => {
      this.setData({ loading: false })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  onReason(e) { this.setData({ reasonKey: e.currentTarget.dataset.key }) },
  onText(e) { this.setData({ reasonText: e.detail.value }) },

  choose() {
    if (this.data.images.length >= 3) return
    wx.chooseMedia({
      count: 3 - this.data.images.length,
      mediaType: ['image'],
      success: r => this.setData({ images: this.data.images.concat(r.tempFiles.map(f => f.tempFilePath)) })
    })
  },

  remove(e) {
    const images = this.data.images.slice()
    images.splice(e.currentTarget.dataset.idx, 1)
    this.setData({ images })
  },

  async submit() {
    const { reasonKey, reasonText, orderNo } = this.data
    if (!reasonKey) { wx.showToast({ title: '选择退款原因', icon: 'none' }); return }
    const reason = reasonText.trim()
    // 与后端 validateReason 同口径：5-300 字
    if (reason.length < 5) { wx.showToast({ title: '说明至少 5 个字', icon: 'none' }); return }
    if (reason.length > 300) { wx.showToast({ title: '说明不能超过 300 字', icon: 'none' }); return }
    // 二次确认（契约 §10.4）
    const go = await new Promise(r => wx.showModal({
      title: '提交退款申请',
      content: '退款申请提交后订单进入退款流程，卖家同意后金额原路退回。',
      confirmText: '提交申请',
      cancelText: '我再想想',
      success: res => r(res.confirm)
    }))
    if (!go) return

    // v1.3 登录门（async 兜底拦截）：退款只能从订单详情进，正常到不了游客态
    if (!(await requireLogin('submit-refund'))) return

    this.setData({ submitting: true })
    try {
      // 退款凭证图选填：逐张上传；后端字段名是 evidence（RefundRequest.Apply）
      const urls = []
      for (const path of this.data.images) {
        const d = await upload(path)
        urls.push(d.url)
      }
      await api.post(`/orders/${orderNo}/refunds`, {
        reasonType: reasonKey,      // 枚举名字符串：NOT_DELIVERED / MISMATCH / DAMAGED / OTHER
        reason,
        evidence: urls
      })
      wx.showToast({ title: '已提交', icon: 'success' })
      setTimeout(() => wx.redirectTo({ url: route.resolveOrderDetailRoute(orderNo, 'BUYER') }), 700)
    } catch (e) {
      wx.showToast({ title: e.message || '提交失败', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  },

})

function fmt2(v) {
  return Number(v || 0).toFixed(2)
}
