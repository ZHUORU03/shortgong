/**
 * 订单域路由 SSOT（与 magic-senior 项目同约定，campus-market 版）。
 *
 * 订单/支付相关跳转路径**只允许在这一处定义**，页面禁止直写；
 * 新增业务类型只改这个文件。
 */
const ROUTES = {
  // 买家视角订单详情
  buyerOrder: '/pages/order-detail/index',
  // 卖家视角订单详情
  sellerOrder: '/pages/order-detail/index',
  // 支付结果页（P07/P07b 同一页，按 pay-status 分态）
  payResult: '/pages/pay-result/index',
  // 上传凭证
  uploadProof: '/pages/upload-proof/index',
  // 申请退款
  refundApply: '/pages/refund-apply/index',
  // 商品详情
  product: '/pages/product-detail/index',
  // 求购详情
  wanted: '/pages/wanted-detail/index'
}

/** 订单详情：buyer/seller 由调用方按 hasActiveOrder/role 传 */
function resolveOrderDetailRoute(orderNo, role) {
  const p = role === 'SELLER' ? ROUTES.sellerOrder : ROUTES.buyerOrder
  return `${p}?orderNo=${orderNo}&role=${role || 'BUYER'}`
}

function resolvePayRoute(orderNo) {
  return `${ROUTES.payResult}?orderNo=${orderNo}`
}

/** 消息中心 targetPath（服务端下发 /pages/... 格式）直接 navigate */
function resolveTargetPath(targetPath) {
  return targetPath || ''
}

module.exports = { ROUTES, resolveOrderDetailRoute, resolvePayRoute, resolveTargetPath }
