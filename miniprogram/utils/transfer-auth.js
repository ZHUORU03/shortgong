/**
 * 免确认收款授权工具（TA01~TA03）。
 *
 * 卖家必须先授权「免确认收款」，成交后的货款才能直接打进微信零钱，
 * 否则每笔都要卖家手动点确认，24 小时不点微信会关单退钱。
 *
 * 状态：0 未授权 / 1 授权中 / 2 已授权。
 */
const { api } = require('./request')
const config = require('./config')

const STATE = { NONE: 0, PENDING: 1, GRANTED: 2 }

/** 当前小程序 AppID：优先运行时读取，兜底用全局配置（模拟器/老基础库可能读不到） */
function appId() {
  try {
    const info = wx.getAccountInfoSync ? wx.getAccountInfoSync() : null
    return (info && info.miniProgram && info.miniProgram.appId) || config.APPID
  } catch (e) {
    return config.APPID
  }
}

/** 查询授权状态；返回 { status, authorized, enabled, authorizationId } */
function fetchStatus() {
  return api.get('/transfer-auth/status')
}

/** 拉起微信授权弹窗，resolve(true) 用户同意，resolve(false) 用户取消 */
function requestMerchantTransfer(packageInfo) {
  return new Promise((resolve, reject) => {
    if (!packageInfo) {
      reject({ code: -1, message: '授权参数缺失，请重试' })
      return
    }
    wx.requestMerchantTransfer({
      mchId: config.MCH_ID,
      appId: appId(),
      package: packageInfo,
      success: () => resolve(true),
      fail: err => {
        const msg = (err && err.errMsg) || ''
        // 用户主动取消不算错误：发布页据返回值提示「已取消授权」即可
        if (/cancel/i.test(msg)) {
          resolve(false)
          return
        }
        reject({ code: -1, message: msg || '授权未完成，请重试' })
      }
    })
  })
}

function sleep(ms) {
  return new Promise(resolve => setTimeout(resolve, ms))
}

/** 授权回调可能比用户点击晚几百毫秒，轮询几次再判定 */
async function waitGranted(attempts, delayMs) {
  for (let i = 0; i < attempts; i++) {
    const st = await fetchStatus()
    if (st.status === STATE.GRANTED) {
      return true
    }
    if (i < attempts - 1) {
      await sleep(delayMs)
    }
  }
  return false
}

/**
 * 确保已授权（发布前强门槛）。
 *
 * @return true 已授权（或支付未启用的开发环境自动放行）；false 用户取消 / 微信侧尚未生效
 * @throws 接口异常原样抛出，由调用方提示
 */
async function ensureAuthorized() {
  const st = await fetchStatus()
  // 后端未开通商家转账（本地开发）时不做门槛，否则没有商户配置的环境无法发布
  if (st.enabled === false) {
    return true
  }
  if (st.status === STATE.GRANTED) {
    return true
  }
  // 卡在「授权中」：微信授权页可能被用户直接杀掉，先重置才能拿到新的 package
  if (st.status === STATE.PENDING) {
    await api.post('/transfer-auth/reset')
  }
  const init = await api.post('/transfer-auth/init')
  if (init.status === STATE.GRANTED) {
    return true
  }
  const agreed = await requestMerchantTransfer(init.packageInfo)
  if (!agreed) {
    return false
  }
  return waitGranted(3, 800)
}

/** 收入页展示用：授权状态 + 主动发起授权（用户点「去授权」） */
async function authorizeFromPage() {
  return ensureAuthorized()
}

module.exports = { STATE, fetchStatus, ensureAuthorized, authorizeFromPage }
