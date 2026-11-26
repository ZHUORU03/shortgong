const { api, imgUrl } = require('../../utils/request')
const route = require('../../utils/order-route')
const fmt = require('../../utils/fmt')
const app = getApp()

/** 排序档位：与后端 GET /products?sort= 契约一致 */
const SORTS = [
  { key: 'NEW', text: '最新发布' },
  { key: 'PRICE_ASC', text: '价格从低到高' },
  { key: 'PRICE_DESC', text: '价格从高到低' }
]

/** 成色枚举名 → 角标文案（后端 ListItem.condLevel 是枚举名字符串，无中文） */
const COND_TEXT = {
  NEW: '全新',
  LIKE_NEW: '9成新',
  LIGHT_USED: '轻微使用',
  HEAVY_USED: '明显使用'
}

/**
 * 选校入口标志位的最长兜底时长（ms）。
 * `wx.navigateTo` 正常会在几十毫秒内回调 complete；超过 1s 还没回调就当回调丢了。
 */
const PUSH_GUARD_MS = 1000

Page({
  data: {
    schoolName: '',
    wantedNewCount: 0,
    wantedPreview: null,
    demoMode: false,
    unread: 0,
    products: [],
    cursor: '',
    hasMore: true,
    loading: true,
    loadingMore: false,
    error: false,
    sortIndex: 0,
    sortText: SORTS[0].text,
    sortOptions: SORTS.map(s => s.text),
    showSort: false,
    onSaleCount: 0,
    countText: '本校在售'
  },

  onShow() {
    this.setData({ demoMode: app.globalData.demoMode === true })
    // 同步自定义 tabBar 选中态（原生 tabBar 换 custom 后必须每页同步）
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 0 })
      // S7：未读数统一走 tab-bar 自身的 syncUnread（登录态才拉，幂等静默）
      Promise.resolve(this.getTabBar().syncUnread()).then(unread => this.setData({ unread: unread || 0 }))
    }
    // v1.2：游客可浏览——学校取本地缓存（游客选校/登录选校共用），没选过才引导去选校页
    const school = app.globalData.school
    // 「是否已选校」必须判 id + name 双有效：脏对象（{id} / {} / 非对象）既显示不出校名，
    // 又会让 `if (!school)` 判真而不回落选校页 —— 这正是「选了学校仍显示选择学校」的成因
    const picked = !!(school && school.id && school.name)
    if (!picked) {
      // 未选校必须**先清场**：注销账号 / 清校后回到首页时，data 里可能还留着上一所学校
      // 的商品列表与在售数；一旦 navigateTo 失败或用户瞬间按返回，就会露出
      // 「选择学校 + 别校商品 + 错校在售数」的混合态
      this.setData({
        schoolName: '',
        wantedNewCount: 0,
        wantedPreview: null,
        products: [],
        cursor: '',
        hasMore: true,
        loading: true,      // 保持骨架态，绝不让旧内容露出来
        error: false,
        onSaleCount: 0,
        countText: '本校在售'
      })
      this.gotoSchoolSelect()
      return
    }
    if (this.data.schoolName !== school.name) {
      this.setData({ schoolName: school.name, wantedPreview: null, wantedNewCount: 0 })
    }
    // 已有内容走静默刷新（不闪骨架）；首次进入才显示骨架
    this.refresh(this.data.products.length > 0)
    this.loadOnSaleCount(school)
  },

  /**
   * 引导选校（首页 onShow 未选校时、点顶部校名切校时共用）。
   *
   * 防重压栈用实例标志位 `_pushingSchool`，**三重复位互为兜底**，任何一个生效即可：
   *   1) `complete`：正常路径（成功/失败都会回调）→ 首选
   *   2) 1s watchdog：回调被丢弃时兜底（navigateTo 正常 1s 内必回调）
   *   3) `onHide`：导航成功必然离开本页 → 最可靠的复位点
   * 没有 2/3 时，一旦 complete 丢失，标志位会永久 true，之后 onShow 自动引导与
   * `goSchool()` 点校名全部静默失效，用户只能杀进程（QA P2-a）。
   *
   * ⚠️ 不能拿「页面栈顶是不是选校页」当主守卫 —— onShow 执行时栈顶必然是首页自己；
   * ⚠️ 也不能在 onShow 复位标志位 —— 会破坏同一 tick 内的防重语义（连压两层）。
   *
   * @param {string} [from] 进入来源，拼成 ?from=xxx（profile = 主动切校，选完 navigateBack）
   */
  gotoSchoolSelect(from) {
    if (this._pushingSchool) return
    const pages = getCurrentPages()
    const top = pages[pages.length - 1]
    if (top && top.route === 'pages/school-select/index') return
    this._pushingSchool = true
    const reset = () => { this._pushingSchool = false }
    const timer = setTimeout(reset, PUSH_GUARD_MS)
    // 只有「未选校引导」这一种场景，跳转失败才该落到错误态；
    // 已有学校时点校名切校失败不能把已渲染的内容切成错误页
    const s = app.globalData.school
    const guiding = !(s && s.id && s.name)
    const url = from ? `/pages/school-select/index?from=${from}` : '/pages/school-select/index'
    wx.navigateTo({
      url,
      complete: () => { clearTimeout(timer); reset() },
      fail: () => {
        clearTimeout(timer)
        reset()
        // 页面栈满等跳转失败：未选校引导会停在无限骨架（loading=true 且无内容），
        // 落错误态让现成的「重新加载」按钮能自救（QA P2-b）
        if (guiding) this.setData({ loading: false, error: true })
      }
    })
  },

  /**
   * 导航成功必然触发 onHide → 复位选校入口标志位，这是最可靠的复位点
   * （navigateTo 的 complete 理论上必回调，但回调丢失时要靠它兜底）。
   * 切 tab / 进详情页也会走到这里，复位本身无害：返回时 onShow 重新判断即可。
   */
  onHide() {
    this._pushingSchool = false
  },

  /**
   * 「本校在售 N」的数量来源：GET /schools/{id} 的 onSaleCount。
   * 商品流接口（/products）只返回分页 list，没有总数，不要用 list.length 冒充。
   */
  loadOnSaleCount(school) {
    if (!school || !school.id) return
    api.get(`/schools/${school.id}`).then(d => {
      const n = d && typeof d.onSaleCount === 'number' ? d.onSaleCount : 0
      this.setData({ onSaleCount: n, countText: n > 0 ? `本校在售 ${n}` : '本校在售' })
    }).catch(() => {
      // 拿不到数量就只显示标题，不显示 0（0 会被误读成「本校没货」）
      this.setData({ countText: '本校在售' })
    })
  },

  /**
   * 错误态重试。
   * ⚠️ 不能直接把 bindtap 指向 refresh：事件对象会被当成 silent 参数（truthy），
   * 于是 `if (!silent)` 不执行 → 不重置 loading/error，请求成功了还停在错误态。
   */
  onRetry() {
    this.refresh(false)
  },

  refresh(silent) {
    // silent=后台静默刷新：不重置 loading（已有内容不被骨架屏顶掉，快速切 tab 不闪）
    if (!silent) this.setData({ loading: true, error: false })
    this.loadWantedPreview()
    api.get('/products', { sort: SORTS[this.data.sortIndex].key }).then(products => {
      this.setData({
        products: (products.list || []).map(this.decorate),
        cursor: products.nextCursor || '',
        hasMore: products.hasMore,
        loading: false
      })
    }).catch(() => {
      // 静默刷新失败：已有内容保持不动，只在真无内容时才显示错误态
      if (!this.data.products.length) {
        this.setData({ loading: false, error: true })
      }
    })
  },

  loadWantedPreview() {
    const school = app.globalData.school
    api.get('/wanted', { limit: 1 }).then(result => {
      if (app.globalData.school !== school) return
      const post = (result.list || [])[0]
      const wantedPreview = post ? {
        ...post,
        timeText: fmt.timeHuman(post.publishAt)
      } : null
      this.setData({ wantedPreview })
    }).catch(() => {})
    api.get('/wanted/new-count').then(result => {
      if (app.globalData.school === school) {
        this.setData({ wantedNewCount: result.weekNewCount || 0 })
      }
    }).catch(() => {})
  },

  decorate(p) {
    const timeText = fmt.timeHuman(p.createTime)
    // 设计稿 meta 是「李同学 · 28 楼 · 2 小时前」= 卖家 + 地点 + 时间。
    // /products 列表项目前只返回 createTime，没有卖家与地点 →
    // 这里按「有就拼、没有就省略」处理，后端补字段后无需改代码即可升级。
    const metaText = [p.sellerName || p.sellerNickname, p.meetPlace || p.place, timeText]
      .filter(Boolean)
      .join(' · ')
    return {
      ...p,
      // 相对路径 → 完整 URL（U01 契约：后端只回 /mk/upload/...）
      cover: imgUrl(p.cover),
      priceText: fmt.money(p.price),
      timeText,
      metaText,
      // 后端 ListItem 只下发 condLevel 枚举名（NEW/LIKE_NEW/...），
      // 角标文案前端映射（与分类页/收藏页同一套口径）
      condText: COND_TEXT[p.condLevel] || ''
    }
  },

  /** 切换排序：重置分页重新拉 */
  onToggleSort() {
    this.setData({ showSort: !this.data.showSort })
  },

  onPickSort(e) {
    const idx = Number(e.currentTarget.dataset.index)
    this.setData({
      sortIndex: idx,
      sortText: SORTS[idx].text,
      showSort: false,
      products: [],
      cursor: '',
      hasMore: true,
      loading: true
    })
    api.get('/products', { sort: SORTS[idx].key }).then(data => {
      this.setData({
        products: (data.list || []).map(this.decorate),
        cursor: data.nextCursor || '',
        hasMore: data.hasMore,
        loading: false
      })
    }).catch(() => this.setData({ loading: false, error: true }))
  },

  onPullDownRefresh() {
    this.refresh()
    wx.stopPullDownRefresh()
  },

  onReachBottom() {
    if (!this.data.hasMore || this.data.loadingMore) return
    this.setData({ loadingMore: true })
    api.get('/products', {
      sort: SORTS[this.data.sortIndex].key,
      cursor: this.data.cursor
    }).then(data => {
      const more = (data.list || []).map(this.decorate)
      this.setData({
        products: this.data.products.concat(more),
        cursor: data.nextCursor || '',
        hasMore: data.hasMore,
        loadingMore: false
      })
    }).catch(() => this.setData({ loadingMore: false }))
  },

  /** 点顶部校名主动切校：带 from=profile，选完校 navigateBack 回本页 */
  goSchool() {
    this.gotoSchoolSelect('profile')
  },
  goSearch() {
    wx.navigateTo({ url: '/pages/search/index' })
  },
  goAllCategory() {
    wx.navigateTo({ url: '/pages/category/index' })
  },
  goWanted() {
    wx.switchTab({ url: '/pages/wanted/index' })
  },
  goWantedPreview() {
    const post = this.data.wantedPreview
    if (post) wx.navigateTo({ url: '/pages/wanted-detail/index?id=' + encodeURIComponent(post.id) })
    else this.goWanted()
  },
  goMessages() {
    wx.switchTab({ url: '/pages/messages/index' })
  },
  goPublish() {
    wx.switchTab({ url: '/pages/publish/index' })
  },
  goDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: `${route.ROUTES.product}?id=${id}` })
  }
})
