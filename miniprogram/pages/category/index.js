Page({
  onLoad(options = {}) {
    this.categoryId = /^\d+$/.test(String(options.categoryId || '')) ? options.categoryId : ''
    this.openBrowse()
  },

  openBrowse() {
    this.setData({ error: false })
    wx.redirectTo({
      url: `/pages/search/index?browse=1&categoryId=${encodeURIComponent(this.categoryId)}`,
      fail: () => this.setData({ error: true })
    })
  }
})
