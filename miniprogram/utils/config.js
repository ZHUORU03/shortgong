/**
 * 全局配置（唯一改这里）。
 *
 * 开发者工具模拟器中的 develop 版本连接本地网关；真机与体验/正式版使用线上 HTTPS。
 */
const isLocalSimulator = typeof wx !== 'undefined'
  && typeof wx.getDeviceInfo === 'function'
  && typeof wx.getAccountInfoSync === 'function'
  && wx.getDeviceInfo().platform === 'devtools'
  && wx.getAccountInfoSync().miniProgram.envVersion === 'develop'
const origin = isLocalSimulator ? 'http://127.0.0.1:18082' : 'https://hyfastservice.com'

const config = {
  IS_LOCAL_SIMULATOR: isLocalSimulator,
  DEMO_ORIGIN: 'http://127.0.0.1:18083',
  BASE_URL: origin + '/mk/api',

  /**
   * 图片资源 base（上传接口返回相对路径 /mk/upload/...，接口说明书 §1.9：
   * 后端不存域名，换 CDN/切 https 不用刷库）。
   * 展示前必须经 utils/request.js 的 imgUrl() 补全；图片和 API 使用同一个域名。
   */
  IMG_BASE: origin,

  /** 订阅消息模板 ID（公众平台 → 订阅消息 → 我的模板；提审前替换占位，T1） */
  SUBSCRIBE_TMPL_PRICE_DROP: 'REPLACE_WITH_REAL_TEMPLATE_ID',

  /** 微信支付商户号（wx.requestMerchantTransfer 必填，与后端 WX_MCH_ID 一致） */
  MCH_ID: '1707684859',

  /** 小程序 AppID（wx.requestMerchantTransfer 必填，与后端 WX_APPID 一致） */
  APPID: 'wx58e0b2c3308470af',

  /** 用户协议版本（与后端 ct_user.agreement_version 对齐） */
  AGREEMENT_VERSION: 'v1.0'
}

module.exports = config
