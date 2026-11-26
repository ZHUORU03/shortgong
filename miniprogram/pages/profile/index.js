const { api, isExplicitLogged, requireLogin, healExplicitFlag, consumeAfterLogin } = require('../../utils/request')
const fmt = require('../../utils/fmt')
const app = getApp()

Page({
  data: {
    me: {},
    overview: {},
    income: null,        // 收入卡（C7）：pendingAmount / totalArrived
    demoMode: false,
    loading: true,
    isLogged: false
  },

  onShow() {
    // 同步自定义 tabBar 选中态（原生 tabBar 换 custom 后必须每页同步）
    if (typeof this.getTabBar === 'function' && this.getTabBar()) {
      this.getTabBar().setData({ selected: 4 })
      // S7：未读数统一同步
      this.getTabBar().syncUnread()
    }
    // 清掉登录前暂存的动作（'profile' 本页无后续动作，消费掉防止被发布页误取）
    consumeAfterLogin()
    this.setData({ demoMode: app.globalData.demoMode === true })
    // v1.3：真登录 = 主动完成过微信登录（孤儿 token 不算），才拉用户数据
    if (!app.globalData.token) {
      this.setData({ isLogged: false, loading: false })
      return
    }
    if (isExplicitLogged()) {
      this.setData({ isLogged: true })
      this.load()
      return
    }
    // token 在、但「真登录」标记丢了（清缓存漏保留键 / 旧版本遗留）：
    // 不能直接判游客——那会让已登录用户看到「点击登录」。
    // healExplicitFlag 会向服务端核实：已绑手机号则补标记自愈；孤儿 token 仍判游客。
    this.selfHealLogin()
  },

  /** 标记缺失时的兜底核实（低频路径，只在异常态触发一次）。
   * 三态（2026-10-27 二轮优化）：
   * - true  = 服务端确认是真登录 → 补标记、显示已登录
   * - null  = 网络异常无法确认 → **同样显示已登录**（token 在手就信 token，
   *           数据拉不到由 load 的 catch 兜底空数据；绝不能因网络抖动把
   *           已登录用户显示成「点击登录」——这正是用户反复反馈的问题）
   * - false = 服务端明确说未绑号/孤儿 token → 游客态 */
  selfHealLogin() {
    healExplicitFlag().then(ok => {
      if (ok === false) {
        this.setData({ isLogged: false, loading: false })
        return
      }
      // ok === true（自愈成功）或 ok === null（网络异常信 token）：一律登录态
      this.setData({ isLogged: true })
      this.load()
    })
  },

  /** 点击头像/昵称区：游客跳登录，已登录跳切校 */
  onAvatarTap() {
    if (!this.data.isLogged) {
      requireLogin('profile')
    } else {
      this.goSchool()
    }
  },

  load() {
    Promise.all([
      api.get('/user/me'),
      api.get('/user/overview'),
      // 收入卡（p16 .income）：Summary 契约 totalArrived/pendingAmount；失败静默不挡页面
      api.get('/settlements/summary').catch(() => null)
    ]).then(([me, overview, summary]) => {
      const o = {
        onSale: overview.onSaleCount || 0,
        favorites: overview.favoriteCount || 0
      }
      this.setData({
        me,
        overview: o,
        income: summary && Number(summary.pendingAmount) > 0 ? {
          pendingText: fmt.money(summary.pendingAmount)
        } : null,
        loading: false
      })
      this.loadWantedCount()
    }).catch(() => {
      this.setData({ loading: false })
    })
  },

  /** 我的求购进行中条数（WantedController GET /wanted/mine，status=ACTIVE）。
   *  Overview 契约没有求购数，单独拉一次 limit=1 拿 hasMore 不行 → 直接拉 ACTIVE 全量计数太重，
   *  折中：limit=20 按 Page.list 长度近似（进行中的求购不会超过 20 条，够用且省一个接口） */
  loadWantedCount() {
    api.get('/wanted/mine', { status: 'ACTIVE', limit: 20 }).then(d => {
      this.setData({ 'overview.activeWanted': (d.list || []).length })
    }).catch(() => {})
  },

  goSchool() {
    wx.navigateTo({ url: '/pages/school-select/index?from=profile' })
  },
  goOrders() {
    wx.navigateTo({ url: '/pages/my-orders/index' })
  },
  goListings() {
    wx.navigateTo({ url: '/pages/my-listings/index' })
  },
  goIncome() {
    wx.navigateTo({ url: '/pages/my-income/index' })
  },
  goFavorites() {
    wx.navigateTo({ url: '/pages/favorites/index' })
  },
  goWantedMine() {
    wx.navigateTo({ url: '/pages/my-listings/index?type=wanted' })
  },
  goSettings() {
    wx.navigateTo({ url: '/pages/settings/index' })
  },
  goNotices() {
    wx.switchTab({ url: '/pages/messages/index' })
  }
})
