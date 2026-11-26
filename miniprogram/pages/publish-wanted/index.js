const { api, requireLogin, consumeAfterLogin } = require('../../utils/request')
const { isSkillCategory } = require('../../utils/wanted-category')
const app = getApp()

/** 手机号格式（与后端 WantedService.PHONE 同口径 ^1[3-9]\d{9}$，选填但填了必须合法） */
const PHONE_RE = /^1[3-9]\d{9}$/

Page({
  data: {
    categories: [],
    catIndex: -1,
    skill: false,
    allowKindChoice: false,
    loadingCategories: true,
    categoryError: false,
    kw: '',
    budgetMin: '',
    budgetMax: '',
    // 成色要求（p21 chips；后端 WantedRequest.Publish.condLevel 收枚举名，可空=不限）
    conds: [
      { key: '', label: '不限成色' },
      { key: 'NEW', label: '全新' },
      { key: 'LIKE_NEW', label: '几乎全新' },
      { key: 'LIGHT_USED', label: '轻微使用' }
    ],
    condKey: '',
    expireDays: 15,   // 求购有效期（configs.wantedExpireDays，后端可调）
    // 补充说明（p21：40 字计数；后端 @Size(max=200)）
    description: '',
    // 交付方式：后端契约 @NotBlank，取值 MEET(面交)/PICKUP(自提点)，默认面交
    deliveryType: 'MEET',
    // 联系方式：手机号/微信号/QQ 至少填一项（后端 Service 校验，缺失报 4005）
    phone: '',
    wechat: '',
    qq: '',
    submitting: false
  },

  onLoad(options = {}) {
    this._options = options
    this.setData({ skill: options.kind === 'skill', kw: String(options.kw || '').slice(0, 40) })
    this.loadCategories()
    // 有效期展示（p21 lock 行）：wantedExpireDays 来自公开配置（当前 15，后端可调）
    api.get('/configs/public').then(c => {
      if (c && c.wantedExpireDays) this.setData({ expireDays: c.wantedExpireDays })
    }).catch(() => {})
  },

  async loadCategories() {
    const options = this._options || {}
    this.setData({ loadingCategories: true, categoryError: false })
    try {
      const result = await api.get('/categories')
      const available = result.list || result
      this._availableCategories = available
      const preset = available.find(category => String(category.id) === String(options.categoryId))
      const skill = options.kind === 'skill' || (options.kind !== 'item' && isSkillCategory(preset))
      const categories = available.filter(category => isSkillCategory(category) === skill)
      const matchedIndex = categories.findIndex(category => String(category.id) === String(options.categoryId))
      this.setData({
        skill, categories, catIndex: matchedIndex < 0 && categories.length === 1 ? 0 : matchedIndex,
        allowKindChoice: options.choose === '1' && available.some(isSkillCategory) &&
          available.some(category => !isSkillCategory(category))
      })
    } catch (_) {
      this.setData({ categoryError: true })
    } finally {
      this.setData({ loadingCategories: false })
    }
  },

  onShow() {
    // 登录页回来：登录前点了「发布求购」→ 自动继续
    const action = consumeAfterLogin()
    if (action === 'submit-wanted') {
      this.submit()
    }
  },

  onKw(e) { this.setData({ kw: e.detail.value }) },
  onKind(e) {
    const skill = e.currentTarget.dataset.kind === 'skill'
    if (skill === this.data.skill) return
    const categories = this._availableCategories.filter(category => isSkillCategory(category) === skill)
    this.setData({ skill, categories, catIndex: categories.length === 1 ? 0 : -1, condKey: '' })
  },
  onMin(e) { this.setData({ budgetMin: e.detail.value }) },
  onMax(e) { this.setData({ budgetMax: e.detail.value }) },
  onCat(e) { this.setData({ catIndex: Number(e.detail.value) }) },
  onCond(e) { this.setData({ condKey: e.currentTarget.dataset.key }) },
  onDesc(e) { this.setData({ description: e.detail.value }) },
  onPhone(e) { this.setData({ phone: e.detail.value }) },
  onWechat(e) { this.setData({ wechat: e.detail.value }) },
  onQq(e) { this.setData({ qq: e.detail.value }) },
  onDelivery(e) { this.setData({ deliveryType: e.currentTarget.dataset.type }) },

  async submit() {
    if (this._submitting || this.data.loadingCategories) return
    const { kw, budgetMin, budgetMax, catIndex, categories, deliveryType, phone, wechat, qq } = this.data
    // 契约（WantedRequest.Publish）：title 2-40 字、分类必填、预算上限必填
    const title = kw.trim()
    if (!title) { wx.showToast({ title: '描述一下想要什么', icon: 'none' }); return }
    if (title.length < 2 || title.length > 40) { wx.showToast({ title: '标题需 2-40 个字', icon: 'none' }); return }
    if (catIndex < 0) { wx.showToast({ title: '请选择分类', icon: 'none' }); return }
    if (!Number.isFinite(Number(budgetMax)) || Number(budgetMax) <= 0) { wx.showToast({ title: '请填写有效的预算上限', icon: 'none' }); return }
    if (budgetMin && Number(budgetMin) > Number(budgetMax)) { wx.showToast({ title: '预算下限不能高于上限', icon: 'none' }); return }
    // 联系方式：至少一项；手机号选填但填了必须合法（与后端 normalizePhone 同口径）
    const hasPhone = !!phone.trim()
    if (!hasPhone && !wechat.trim() && !qq.trim()) { wx.showToast({ title: '请至少留一种联系方式', icon: 'none' }); return }
    if (hasPhone && !PHONE_RE.test(phone.trim())) { wx.showToast({ title: '请填写 11 位手机号', icon: 'none' }); return }

    this._submitting = true
    try {
      if (!(await requireLogin('submit-wanted'))) return
      this.setData({ submitting: true })
      // 契约结构（WantedRequest.Publish）：金额传字符串由后端转 BigDecimal；
      // condLevel 空串不传（后端 parse(null)=null=「不限成色」）；description 200 字内；
      // 联系方式只传填了的项；不传 expectDays（后端无此字段，有效期由服务端配置 15 天）
      const body = {
        title,
        categoryId: String(categories[catIndex].id),
        budgetMin: budgetMin ? String(Number(budgetMin).toFixed(2)) : '',
        budgetMax: String(Number(budgetMax).toFixed(2)),
        deliveryType,
        ...(this.data.condKey ? { condLevel: this.data.condKey } : {}),
        description: this.data.description.trim() || undefined,
        phone: hasPhone ? phone.trim() : undefined,
        wechat: wechat.trim() || undefined,
        qq: qq.trim() || undefined
      }
      await api.post('/wanted', body)
      wx.showToast({ title: '已发布', icon: 'success' })
      // 回广场前清掉分类筛选：广场实例会保留上次点的分类 chips，
      // 若新帖不属于该分类，回来第一屏就没有自己刚发的那条（看起来像「广场不显示我的求购」）
      app.globalData.wantedResetFilter = true
      setTimeout(() => wx.switchTab({ url: '/pages/wanted/index' }), 800)
    } catch (e) {
      // v1.3 真用户门槛：后端 1108 = 未绑手机号 → 回登录页补授权，回来自动重提交
      if (e.code === 1108) {
        wx.showToast({ title: '发布前请先完成手机号授权', icon: 'none' })
        setTimeout(() => {
          requireLogin('submit-wanted')
        }, 600)
        return
      }
      // v1.3.2 自愈：1007 = token 无学校 → 补 A05 换校后自动重提交
      if (e.code === 1007 && app.globalData.school && app.globalData.school.id) {
        try {
          const d = await api.put('/user/school', { schoolId: app.globalData.school.id })
          if (d && d.token) app.setToken(d.token)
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
  }
})
