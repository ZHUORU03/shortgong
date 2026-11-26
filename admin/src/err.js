import { ElMessage } from 'element-plus'

/**
 * 统一错误提示。
 *
 * 后端契约（§1.2 Result.fail）的业务错误字段是 `msg`；`message` 兜底兼容
 * 前端自己构造的 Error 对象（如导出失败的 HTTP 错误）与历史响应。
 */
export function showErr(e) {
  ElMessage.error(e?.msg || e?.message || '操作失败')
}
