const { api } = require('../../utils/request')
const { ROUTES } = require('../../utils/order-route')
const { timeHuman } = require('../../utils/fmt')
const { isSkillCategory, formatWantedBudget } = require('../../utils/wanted-category')

const TYPES = [
  { key: 'all', label: '全部' },
  { key: 'item', label: '找物品' },
  { key: 'skill', label: '找技能' }
]

function matchesType(type, isSkill) {
  return type === 'all' || (type === 'skill' ? isSkill : !isSkill)
}

Page({
  data: {
    list: [],
    categories: [],
    filteredCategories: [],
    types: TYPES,
    skillAvailable: false,
    activeType: 'all',
    activeCatId: '',
    loading: true,
    loadingMore: false,
    loadError: false,
    cursor: '',
    hasMore: false
  },

  onShow() {
    const tabBar = typeof this.getTabBar === 'function' && this.getTabBar()
    if (tabBar) {
      tabBar.setData({ selected: 1 })
      tabBar.syncUnread()
    }
    const global = getApp().globalData
    if (global.wantedResetFilter) {
      global.wantedResetFilter = false
      this.setData({ activeType: 'all', activeCatId: '', filteredCategories: this.data.categories, list: [] })
    }
    if (!this.data.categories.length) {
      api.get('/categories').then(data => {
        const categories = (data.list || data)
          .map(category => ({ ...category, id: String(category.id) }))
          .sort((a, b) => Number(isSkillCategory(b)) - Number(isSkillCategory(a)))
        this.setData({
          categories,
          skillAvailable: categories.some(isSkillCategory),
          filteredCategories: categories.filter(category => matchesType(this.data.activeType, isSkillCategory(category)))
        })
      }).catch(() => {})
    }
    this.refresh()
  },

  refresh() {
    this.setData({ loading: !this.data.list.length, loadError: false, loadingMore: false, cursor: '', hasMore: false })
    this.fetchList(false)
  },

  async fetchList(append) {
    const sequence = (this._sequence || 0) + 1
    this._sequence = sequence
    const { activeCatId, activeType, cursor } = this.data
    try {
      const result = await api.get('/wanted', {
        categoryId: activeCatId || undefined,
        cursor: append && cursor ? cursor : undefined
      })
      if (this._sequence !== sequence) return
      const list = (result.list || []).map(wanted => ({
        ...wanted,
        isSkill: isSkillCategory(wanted.categoryName),
        budgetText: formatWantedBudget(wanted),
        timeText: timeHuman(wanted.publishAt)
      })).filter(wanted => matchesType(activeType, wanted.isSkill))
      const nextCursor = result.nextCursor || ''
      this.setData({
        list: append ? this.data.list.concat(list) : list,
        cursor: nextCursor,
        hasMore: !!result.hasMore && !!nextCursor && nextCursor !== cursor,
        loading: false,
        loadingMore: false
      })
    } catch (error) {
      if (this._sequence !== sequence) return
      this.setData({ loading: false, loadingMore: false, loadError: !append && !this.data.list.length })
      if (append) wx.showToast({ title: error.message || '暂时无法加载下一页', icon: 'none' })
    }
  },

  onRetry() { this.refresh() },

  onType(e) {
    const activeType = e.currentTarget.dataset.type
    if (activeType === this.data.activeType) return
    this.setData({
      activeType, activeCatId: '', list: [],
      filteredCategories: this.data.categories.filter(category => matchesType(activeType, isSkillCategory(category)))
    })
    this.refresh()
  },

  onCat(e) {
    const activeCatId = String(e.currentTarget.dataset.id || '')
    if (activeCatId === this.data.activeCatId) return
    this.setData({ activeCatId, list: [] })
    this.refresh()
  },

  onReachBottom() {
    if (this.data.list.length) this.loadMore()
  },

  loadMore() {
    if (!this.data.hasMore || this.data.loading || this.data.loadingMore) return
    this.setData({ loadingMore: true })
    this.fetchList(true)
  },

  goDetail(e) {
    wx.navigateTo({ url: `${ROUTES.wanted}?id=${e.currentTarget.dataset.id}` })
  },

  goPublish() {
    const { activeType, activeCatId } = this.data
    const kind = activeType === 'all' ? '' : activeType
    wx.navigateTo({
      url: '/pages/publish-wanted/index?choose=1&kind=' + kind + '&categoryId=' + encodeURIComponent(activeCatId)
    })
  }
})
