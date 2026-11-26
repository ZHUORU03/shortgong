const { api, requireLogin, consumeAfterLogin, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const app = getApp()

/** 给卖家留言的字段名：后端 OrderRequest.Create.remark（@Size max=100） */
const NOTE_FIELD = 'remark'

Page({
  data: {
    productId: null,
    p: null,
    // 下单时的商品价格快照（expectedPrice）：提交原样带回，后端比对检测「下单瞬间卖家改价」
    expectedPrice: '',
    contact: { name: '', phone: '' },
    deliveryType: 'MEET',     // 本期唯一方式：校内当面交付（保留字段传值，不破坏后端契约）
    meetPlace: '',
    note: '',                 // 给卖家留言（选填，随 remark 字段提交，≤100 字）
    submitting: false,
    loading: true
  },

  onLoad(options) {
    this.setData({ productId: Number(options.productId) })
  },

  onShow() {
    // v1.2：游客可进下单页看金额明细；提交时 requireLogin 拦截
    const action = consumeAfterLogin()
    if (action === 'submit-order') {
      this.submit()
      return
    }
    // 游客直链进入下单页（如分享链接）：仍可浏览，提交时才登录
    this.load()
  },

  load() {
    this.setData({ loading: true })
    api.get('/orders/confirm-info', { productId: this.data.productId }).then(d => {
      const product = d.product || {}
      // 副信息「成色 · 学校 · 楼栋」：缺段省略，缺学校回落 sellerName
      const metaParts = []
      if (product.condText) metaParts.push(product.condText)
      if (product.schoolName) metaParts.push(product.schoolName)
      if (product.building) metaParts.push(product.building)
      this.setData({
        p: {
          ...product,
          // 相对路径 → 完整 URL（U01 契约）
          cover: imgUrl(product.cover),
          // 金额统一两位小数 + 千分位（fmt.money2）
          priceText: fmt.money2(product.price),
          metaText: metaParts.join(' · ') || product.sellerName || ''
        },
        // expectedPrice 用原始值（数字或字符串）转字符串，后端 MoneyUtil.eq 按 BigDecimal
        // compareTo 比对，"45" 与 "45.00" 等价——保留原始字符串即可，不做本地格式化
        expectedPrice: product.price === null || product.price === undefined ? '' : String(product.price),
        // 契约 §10.1：买家侧服务费只写「由卖家承担」，不出具体金额
        crossSchool: d.crossSchool || false,
        loading: false
      })
    }).catch(e => {
      this.setData({ loading: false })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  onContact(e) { this.setData({ 'contact.name': e.detail.value }) },
  onPhone(e) { this.setData({ 'contact.phone': e.detail.value }) },
  onMeet(e) { this.setData({ meetPlace: e.detail.value }) },
  onNote(e) { this.setData({ note: e.detail.value }) },

  async submit() {
    if (app.globalData.demoMode) {
      wx.showToast({ title: '演示模式不提交真实订单', icon: 'none' })
      return
    }
    // 提交中防重入（WXML 不用动态事件名，方法内自守卫）
    if (this.data.submitting) return
    const { contact, deliveryType, meetPlace, crossSchool, expectedPrice } = this.data
    if (!contact.name.trim()) { wx.showToast({ title: '填写联系称呼', icon: 'none' }); return }
    // 后端 OrderRequest.Create.phone 校验 ^1[3-9]\d{9}$：前端同口径拦截，给出明确文案
    if (!/^1[3-9]\d{9}$/.test(contact.phone.trim())) { wx.showToast({ title: '请填写 11 位手机号', icon: 'none' }); return }
    if (deliveryType === 'MEET' && !meetPlace.trim()) { wx.showToast({ title: '填写约见地点', icon: 'none' }); return }
    // expectedPrice 是 @NotBlank 契约字段（价格变更检测），confirm-info 未回价格时兜底
    if (!expectedPrice) { wx.showToast({ title: '商品价格加载中，请稍后再试', icon: 'none' }); return }

    // v1.3 登录门（async）：游客/未绑号 → 跳登录页，成功回本页自动继续下单
    if (!(await requireLogin('submit-order'))) return

    // 跨校：先弹窗确认（FR-403）
    if (crossSchool) {
      const go = await new Promise(r => wx.showModal({
        title: '跨校购买',
        content: '该商品来自其他学校，切换学校后才能下单，不影响已有订单。',
        confirmText: '切换并购买',
        success: res => r(res.confirm)
      }))
      if (!go) return
      try {
        // 切到商品所属学校。⚠️ schoolId 为空时**绝不能**调 setSchool：
        // 后端 confirm-info 的 product 契约只有 {id,title,cover,condLevel,condText,price}，
        // 没有 schoolId/schoolName，无脑写入会得到 {}（= 首页永远显示「选择学校」的脏 school）
        const { schoolId, schoolName } = this.data.p || {}
        if (!schoolId) {
          wx.showToast({ title: '商品学校信息缺失，暂不能跨校下单', icon: 'none' })
          return
        }
        const d = await api.put('/user/school', { schoolId })
        if (d && d.token) app.setToken(d.token)
        app.setSchool({ id: schoolId, name: (d && d.school && d.school.name) || schoolName })
      } catch (e) {
        wx.showToast({ title: e.message || '切校失败', icon: 'none' }); return
      }
    }

    this.setData({ submitting: true })
    try {
      const payload = {
        productId: this.data.productId,
        contactName: contact.name.trim(),
        // 后端字段名是 phone（OrderRequest.Create），旧名 contactPhone 后端收不到会 400
        phone: contact.phone.trim(),
        deliveryType,
        meetPlace: deliveryType === 'MEET' ? meetPlace.trim() : '',
        // 价格变更检测：带上加载确认页时的商品价格快照
        expectedPrice
      }
      // 留言（选填）：随 OrderRequest.Create.remark 提交，≤100 字（wxml maxlength 已对齐）
      if (this.data.note.trim()) {
        payload[NOTE_FIELD] = this.data.note.trim()
      }
      const d = await api.post('/orders', payload)
      // 下单即唤起支付（payParams 由后端返回）
      wx.requestPayment({
        ...d.payParams,
        success: () => wx.redirectTo({ url: `${route.resolvePayRoute(d.orderNo)}?status=SUCCESS` }),
        fail: () => wx.redirectTo({ url: `${route.resolvePayRoute(d.orderNo)}?status=FAIL` })
      })
    } catch (e) {
      // v1.3 真用户门槛：后端 1108 = 未绑手机号 → 回登录页补授权，回来自动重提交
      if (e.code === 1108) {
        wx.showToast({ title: '下单前请先完成手机号授权', icon: 'none' })
        setTimeout(() => {
          requireLogin('submit-order')
        }, 600)
        return
      }
      wx.showToast({ title: e.message || '下单失败', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  }
})
