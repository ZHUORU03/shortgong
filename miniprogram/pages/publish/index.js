const { api, upload, requireLogin, consumeAfterLogin, imgUrl } = require('../../utils/request')
const { ensureAuthorized } = require('../../utils/transfer-auth')
const { isSkillCategory } = require('../../utils/wanted-category')
const fmt = require('../../utils/fmt')
const app = getApp()

/**
 * 成色下标 → 后端枚举名（ProductEnums.Cond，@NotBlank 契约收枚举名字符串）。
 * chips 顺序 = condLevels 数组顺序 = 枚举 code 1/2/3/4 顺序。
 */
const COND_LEVEL_NAMES = ['NEW', 'LIKE_NEW', 'LIGHT_USED', 'HEAVY_USED']
/** 手机号格式（选填，但填了必须合法——与后端 ContactRequest 校验同口径） */
const PHONE_RE = /^1[3-9]\d{9}$/

function blankForm() {
  return {
    images: [],
    title: '',
    description: '',
    catIndex: -1,
    condIndex: 2,
    deliveryType: 'MEET',
    meetPlace: '',
    contact: { phone: '', wechat: '', qq: '' },
    origPrice: '',
    price: '',
    settleText: '0.00',
    feeText: ''
  }
}

Page({
  data: {
    ...blankForm(),
    // 编辑态（已有商品 id 时）
    editId: null,
    // 从求购详情「我有，去发布」带入
    fromWanted: null,
    formOpen: false,
    loadError: false,
    categories: [],
    condLevels: ['全新', '几乎全新', '轻微使用', '明显使用'],
    // 结算条（§10.1：发布页必须给「买家实付 / 你到手」）
    feeRate: 0.02,
    feeMin: 0.5,
    aiQuota: null,
    aiSuggesting: false,
    submitting: false,
    loading: false
  },

  onLoad(options = {}) {
    this.setData({
      editId: options.id || null,
      fromWanted: options.fromWanted || null,
      formOpen: !!(options.id || options.fromWanted || options.categoryId)
    })
    this.bootstrap(options)
  },

  onShow() {
    // 同步自定义 tabBar 选中态（原生 tabBar 换 custom 后必须每页同步）
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 2 })
      // S7：未读数统一同步
      this.getTabBar().syncUnread()
    }
    const preset = app.globalData.publishPreset
    if (preset) {
      app.globalData.publishPreset = null
      this.setData({
        ...blankForm(),
        formOpen: true,
        editId: preset.editId || null,
        fromWanted: preset.fromWanted || null
      })
      this.bootstrap(preset)
    }
    if (consumeAfterLogin() === 'submit-publish' && this.data.formOpen) this.submit()
  },

  showChooser() {
    if (this.data.submitting) return
    const reset = this.data.editId || this.data.fromWanted ? blankForm() : {}
    this.setData({ ...reset, formOpen: false, editId: null, fromWanted: null })
  },

  openProductForm() {
    this.setData({ formOpen: true })
    if (!this.data.categories.length && !this.data.loading) this.bootstrap()
  },

  openWantedForm(e) {
    const kind = e.currentTarget.dataset.kind
    wx.navigateTo({ url: `/pages/publish-wanted/index?kind=${kind}` })
  },

  retryBootstrap() { this.bootstrap(this._lastOptions) },

  bootstrap(options = {}) {
    this._lastOptions = options
    const sequence = (this._loadSequence || 0) + 1
    this._loadSequence = sequence
    this.setData({ loading: true, loadError: false })
    const editId = this.data.editId
    api.get('/categories').then(d => {
      if (this._loadSequence !== sequence) return
      const allCategories = d.list || d
      const categories = allCategories.filter(category => !isSkillCategory(category))
      const selectedId = options.categoryId || this.data.categories[this.data.catIndex]?.id
      const catIndex = categories.findIndex(category => String(category.id) === String(selectedId))
      this.setData({ categories, catIndex, loading: !!editId })
      if (editId) {
        return api.get(`/products/${editId}`).then(p => {
          if (this._loadSequence !== sequence || this.data.editId !== editId) return
          const editCategories = allCategories.filter(category => !isSkillCategory(category) || String(category.id) === String(p.categoryId))
          // condLevel 接口回枚举名字符串（NEW/LIKE_NEW/…）；condLevelText 不存在时按枚举名反查中文
          const condName = p.condLevel || ''
          let condIndex = this.data.condLevels.indexOf(p.condLevelText || '')
          if (condIndex < 0) condIndex = COND_LEVEL_NAMES.indexOf(condName)
          // images 是 ImageItem{url,...} 对象数组（ProductVO.ImageItem）——
          // 统一解包成 url 字符串数组 + 补全域名（U01 契约：后端存相对路径），
          // 与 choose() 存的本地临时路径同构；展示用完整 URL，提交时 submit() 会剥回相对路径
          const imgs = (p.images || []).map(im => imgUrl(typeof im === 'string' ? im : im.url))
          this.setData({
            images: imgs,
            title: p.title,
            description: p.description,
            categories: editCategories,
            catIndex: editCategories.findIndex(category => String(category.id) === String(p.categoryId)),
            condIndex: Math.max(0, condIndex),
            deliveryType: p.deliveryType || 'MEET',
            meetPlace: p.meetPlace || '',
            origPrice: p.origPrice ? String(p.origPrice) : '',
            price: String(p.price),
            // 编辑态联系方式留空：详情接口不回显密文联系方式（属隐私字段，仅查看接口解密），
            // 无法回填；后端校验「至少一项」，用户不改则需重填一项
            contact: { phone: '', wechat: '', qq: '' },
            loading: false
          })
          this.calcSettle()
        })
      }
      if (app.globalData.token) {
        return api.get('/ai/quota').then(q => {
          if (this._loadSequence === sequence) this.setData({ aiQuota: q })
        }).catch(() => {})
      }
    }).catch(e => {
      if (this._loadSequence !== sequence) return
      this.setData({ loading: false, loadError: true })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    })
  },

  /* ---------------- 表单交互 ---------------- */

  choose() {
    if (this.data.images.length >= 9) return
    wx.chooseMedia({
      count: 9 - this.data.images.length,
      mediaType: ['image'],
      success: r => this.setData({ images: this.data.images.concat(r.tempFiles.map(f => f.tempFilePath)) })
    })
  },
  remove(e) {
    const images = this.data.images.slice()
    images.splice(e.currentTarget.dataset.idx, 1)
    this.setData({ images })
  },
  onTitle(e) { this.setData({ title: e.detail.value }) },
  onDesc(e) { this.setData({ description: e.detail.value }) },
  onOrig(e) { this.setData({ origPrice: e.detail.value }) },
  onPrice(e) {
    this.setData({ price: e.detail.value })
    this.calcSettle()
  },
  onMeet(e) { this.setData({ meetPlace: e.detail.value }) },
  onCat(e) { this.setData({ catIndex: Number(e.detail.value) }) },
  // 成色改为胶囊直接点选（设计稿 p13 chiprow，替代原 picker）
  onCondTap(e) { this.setData({ condIndex: Number(e.currentTarget.dataset.idx) }) },
  onDelivery(e) { this.setData({ deliveryType: e.currentTarget.dataset.type }) },
  onContactPhone(e) { this.setData({ 'contact.phone': e.detail.value }) },
  onContactWechat(e) { this.setData({ 'contact.wechat': e.detail.value }) },
  onContactQq(e) { this.setData({ 'contact.qq': e.detail.value }) },

  /** 结算条：服务费 2%（最低 0.5，后端 PlatformFeeCalculator 口径前端只算下限展示） */
  calcSettle() {
    const price = Number(this.data.price)
    if (!price || price <= 0) {
      this.setData({ settleText: '0.00', feeText: '' })
      return
    }
    const fee = Math.max(price * this.data.feeRate, this.data.feeMin)
    this.setData({ settleText: fmt.money(Math.max(price - fee, 0.01)), feeText: fmt.money(fee) })
  },

  /* ---------------- AI 帮写（AI01，失败降级本地模板） ---------------- */

  async onAiSuggest() {
    if (!this.data.images.length) {
      wx.showToast({ title: '先选 1 张图再让 AI 帮写', icon: 'none' }); return
    }
    if (this.data.aiSuggesting) return
    this.setData({ aiSuggesting: true })
    wx.showLoading({ title: 'AI 思考中…' })
    try {
      // 先传首图（AI01 需要图片）
      const up = await upload(this.data.images[0])
      const d = await api.post('/ai/publish-suggest', {
        imageUrl: up.url,
        categoryId: this.data.catIndex >= 0 ? this.data.categories[this.data.catIndex].id : null,
        categoryName: this.data.catIndex >= 0 ? this.data.categories[this.data.catIndex].name : '',
        titleDraft: this.data.title
      })
      this.setData({
        title: d.title || this.data.title,
        description: d.description || this.data.description
      })
      wx.showToast({ title: d.source === 'AI' ? 'AI 已生成' : '已按规则生成', icon: 'none' })
    } catch (e) {
      wx.showToast({ title: e.message || 'AI 帮写失败，可手填', icon: 'none' })
    } finally {
      this.setData({ aiSuggesting: false })
      wx.hideLoading()
    }
  },

  /* ---------------- 提交 ---------------- */

  async submit() {
    if (this._submitting) return
    const { images, title, description, catIndex, categories, price, origPrice,
            deliveryType, meetPlace, contact } = this.data
    if (!images.length) { wx.showToast({ title: '至少 1 张图', icon: 'none' }); return }
    if (!title.trim()) { wx.showToast({ title: '填写标题', icon: 'none' }); return }
    if (title.trim().length < 2) { wx.showToast({ title: '标题至少 2 个字', icon: 'none' }); return }
    if (catIndex < 0) { wx.showToast({ title: '选择分类', icon: 'none' }); return }
    if (!price || Number(price) <= 0) { wx.showToast({ title: '填写售价', icon: 'none' }); return }
    // 后端契约：描述 10-1000 字（MIN_DESCRIPTION=10）——短描述会被 1001 拒掉，
    // 必须在提交前拦住并说清，否则用户只看到「发布失败」
    if ((description || '').trim().length < 10) {
      wx.showToast({ title: '描述至少 10 个字，介绍下成色和转手原因', icon: 'none', duration: 2500 })
      return
    }
    // 后端契约：面交必填约见地点（deliveryType 默认 MEET，不填直接被拒）
    if (deliveryType === 'MEET' && !meetPlace.trim()) {
      wx.showToast({ title: '面交请填写约见地点', icon: 'none' })
      return
    }

    // 联系方式契约（ContactRequest）：三项至少填一项；手机号选填但填了必须 11 位合法
    const phone = (contact.phone || '').trim()
    const wechat = (contact.wechat || '').trim()
    const qq = (contact.qq || '').trim()
    if (!phone && !wechat && !qq) { wx.showToast({ title: '请至少填写一种联系方式', icon: 'none' }); return }
    if (phone && !PHONE_RE.test(phone)) { wx.showToast({ title: '请填写 11 位手机号', icon: 'none' }); return }

    this._submitting = true
    try {
      if (!(await requireLogin('submit-publish'))) return
      // 新商品依然沿用已有收款授权规则。
      if (!this.data.editId) {
        const authorized = await ensureAuthorized()
        if (!authorized) {
          wx.showToast({ title: '完成收款授权后才能发布', icon: 'none', duration: 2500 })
          return
        }
      }

      this.setData({ submitting: true })
      wx.showLoading({ title: '发布中…' })
      const urls = []
      for (const path of images) {
        // 编辑态回填的已有图是「IMG_BASE + /mk/upload/...」完整 URL → 剥回相对路径原样提交
        //（后端 isUploadUrl 只认 /mk/upload/ 前缀）。本地临时文件（wxfile://、
        // 开发者工具的 http://tmp/...）不含 /mk/upload/，照常走上传——
        // 不能用 ^https?: 判断，否则工具里临时路径被当「已上传」直接提交必被 1001 拒
        const m = typeof path === 'string' ? path.match(/^(?:https?:\/\/[^/]+)?(\/mk\/upload\/.+)$/) : null
        if (m) { urls.push(m[1]); continue }
        const d = await upload(path)
        urls.push(d.url)
      }
      const body = {
        images: urls,
        title: title.trim(),
        description: description.trim(),
        categoryId: categories[catIndex].id,
        // 契约收枚举名字符串（ProductEnums.Cond），不是数字 code
        condLevel: COND_LEVEL_NAMES[this.data.condIndex] || 'LIGHT_USED',
        deliveryType,
        meetPlace: deliveryType === 'MEET' ? meetPlace.trim() : '',
        origPrice: origPrice ? Number(origPrice) : null,
        price: Number(price),
        // 嵌套契约：contact 三项至少一项（只传填了的，trim 后为空不传）
        contact: {
          ...(phone ? { phone } : {}),
          ...(wechat ? { wechat } : {}),
          ...(qq ? { qq } : {})
        }
      }
      const editId = this.data.editId
      const fromWanted = this.data.fromWanted
      if (editId) {
        await api.put(`/products/${editId}`, body)
      } else {
        await api.post('/products', body)
      }
      wx.hideLoading()
      wx.showToast({ title: editId ? '已保存' : '已发布', icon: 'success' })
      this.setData({ ...blankForm(), formOpen: false, editId: null, fromWanted: null })
      setTimeout(() => {
        if (fromWanted) {
          wx.switchTab({ url: '/pages/wanted/index' })
        } else {
          wx.redirectTo({ url: '/pages/my-listings/index' })
        }
      }, 700)
    } catch (e) {
      wx.hideLoading()
      // v1.3 真用户门槛：后端 1108 = 未绑手机号 → 回登录页补授权，回来自动重提交
      if (e.code === 1108) {
        wx.showToast({ title: '发布前请先完成手机号授权', icon: 'none' })
        setTimeout(() => { requireLogin('submit-publish') }, 600)
        return
      }
      // 3402：后端收款授权强门槛未通过（授权被撤销/并发入口绕过），提示后由用户重试
      if (e.code === 3402) {
        wx.showToast({ title: '请先完成收款授权', icon: 'none' })
        return
      }
      // v1.3.2 自愈：1007 = token 无学校 → 用本地学校补 A05 换校，成功后自动重提交
      if (e.code === 1007 && app.globalData.school && app.globalData.school.id) {
        try {
          const d = await api.put('/user/school', { schoolId: app.globalData.school.id })
          if (d && d.token) app.setToken(d.token)
          wx.hideLoading()
          wx.showToast({ title: '学校信息已同步，正在重新发布…', icon: 'none' })
          setTimeout(() => this.submit(), 700)
        } catch (e2) {
          wx.showToast({ title: '请先选择学校', icon: 'none' })
          setTimeout(() => wx.navigateTo({ url: '/pages/school-select/index?from=submit' }), 600)
        }
        return
      }
      wx.showToast({ title: e.message || '发布失败', icon: 'none' })
    } finally {
      this._submitting = false
      this.setData({ submitting: false })
    }
  },

})
