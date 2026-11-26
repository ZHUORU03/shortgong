const { api, upload } = require('../../utils/request')
const route = require('../../utils/order-route')

// 快捷文案 chip（p11 .quick 三条原样）
const QUICK_TEXTS = ['已放快递柜', '当面交付', '已放宿舍楼下']

Page({
  data: {
    orderNo: '',
    images: [],      // 1~3 张
    note: '',
    quickTexts: QUICK_TEXTS,
    submitting: false
  },

  onLoad(options) {
    this.setData({ orderNo: options.orderNo || '' })
  },

  choose() {
    if (this.data.images.length >= 3) {
      wx.showToast({ title: '最多 3 张', icon: 'none' }); return
    }
    wx.chooseMedia({
      count: 3 - this.data.images.length,
      mediaType: ['image'],
      success: r => {
        this.setData({ images: this.data.images.concat(r.tempFiles.map(f => f.tempFilePath)) })
      }
    })
  },

  remove(e) {
    const idx = e.currentTarget.dataset.idx
    const images = this.data.images.slice()
    images.splice(idx, 1)
    this.setData({ images })
  },

  onNote(e) { this.setData({ note: e.detail.value }) },

  /** 快捷文案 chip：追加到说明尾部（已有内容时空格衔接，不覆盖用户已写内容） */
  onQuick(e) {
    const t = e.currentTarget.dataset.text
    const cur = this.data.note.trim()
    if (cur.indexOf(t) >= 0) return                      // 已写过不重复追加
    this.setData({ note: cur ? `${cur}，${t}` : t })
  },

  async submit() {
    if (!this.data.images.length) {
      wx.showToast({ title: '至少 1 张凭证', icon: 'none' }); return
    }
    // 交付说明必填（p11 em>*；后端 @Size(max=200)，min 侧前端把住 5 字防「嗯」式说明）
    const note = this.data.note.trim()
    if (note.length < 5) {
      wx.showToast({ title: '填写交付说明（至少 5 个字）', icon: 'none' }); return
    }
    if (note.length > 200) {
      wx.showToast({ title: '说明不能超过 200 字', icon: 'none' }); return
    }
    this.setData({ submitting: true })
    try {
      // 逐张上传（POST /upload/image），再提交 proof；note 落 ct_order_log.remark（OrderRequest.Proof 契约）
      const urls = []
      for (const path of this.data.images) {
        const d = await upload(path)
        urls.push(d.url)
      }
      await api.post(`/orders/${this.data.orderNo}/proof`, { images: urls, note })
      wx.showToast({ title: '凭证已提交', icon: 'success' })
      setTimeout(() => wx.redirectTo({ url: route.resolveOrderDetailRoute(this.data.orderNo, 'SELLER') }), 700)
    } catch (e) {
      wx.showToast({ title: e.message || '提交失败', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  },

})
