/**
 * 自定义 tabBar，负责主题图标与当前页选中态。
 *
 * 用法：app.json 里 tabBar.custom = true，本组件即接管底部导航。
 * 各 tab 页 onShow 里需同步选中态：
 *   if (typeof this.getTabBar === 'function' && this.getTabBar()) {
 *     this.getTabBar().setData({ selected: N })
 *   }
 *
 * 未读数：消息页/首页 onShow 调 syncUnread()（登录态才拉，幂等静默），
 * 组件 data.unread 驱动 wxml 红点。⚠️ wx.setTabBarBadge 对 custom tabBar 无效，勿用。
 */
Component({
  data: {
    selected: 0,
    unread: 0,
    list: [
      { path: '/pages/home/index', text: '逛校园', image: '/assets/campfire/tab-campus.webp' },
      { path: '/pages/wanted/index', text: '找同学', image: '/assets/campfire/tab-classmates.webp' },
      { path: '/pages/publish/index', text: '发布', image: '/assets/campfire/tab-publish.webp', art: 'ti-publish' },
      // 兼容现有 wx.switchTab 和历史入口，通知从首页铃铛进入。
      { path: '/pages/messages/index', hidden: true },
      { path: '/pages/profile/index', text: '我的', image: '/assets/campfire/badge.webp', art: 'ti-avatar' }
    ]
  },

  lifetimes: {
    attached() {
      // 冷启动先自拉一次未读（登录态才拉）；后续由各 tab 页 onShow 的 syncUnread 刷新
      this.syncUnread()
    }
  },

  methods: {
    onTap(e) {
      const { path, index } = e.currentTarget.dataset
      if (index === this.data.selected) return
      wx.switchTab({ url: path })
      // 选中态由目标页 onShow 同步，避免闪动
    },

    /** 未读数同步（幂等静默）：无 token 直接清零不请求 */
    syncUnread() {
      const token = (getApp().globalData && getApp().globalData.token) || ''
      if (!token) {
        if (this.data.unread !== 0) this.setData({ unread: 0 })
        return Promise.resolve(0)
      }
      // ⚠️ 本文件在 miniprogram/custom-tab-bar/ 下，utils 是上一级不是上两级
      // （写成 ../../ 会解析到项目根，require 直接抛 can not find module，
      // 且该异常会同步打断 tab 页 onShow —— 首页 refresh 因此从未执行）
      getApp().globalData.__unreadReq = getApp().globalData.__unreadReq ||
        require('../utils/request').api.get('/messages/unread-count').catch(() => null)
      return getApp().globalData.__unreadReq.then(d => {
        getApp().globalData.__unreadReq = null
        const n = d && typeof d.total === 'number' ? d.total : 0
        if (n !== this.data.unread) this.setData({ unread: n })
        return n
      })
    }
  }
})
