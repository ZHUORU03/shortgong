/**
 * 格式化工具。
 * 时间一律人话（契约 §10.5）；金额两位小数。
 */

/** ¥89.00 */
function money(v) {
  if (v === null || v === undefined || v === '') return '0.00'
  const n = Number(v)
  if (Number.isNaN(n)) return String(v)
  return n.toFixed(2)
}

/** ¥1,980.00：两位小数 + 千分位（订单/金额明细类页面用，设计稿金额口径） */
function money2(v) {
  if (v === null || v === undefined || v === '') return '0.00'
  const n = Number(v)
  if (Number.isNaN(n)) return String(v)
  const neg = n < 0
  const fixed = Math.abs(n).toFixed(2)
  const grouped = fixed.split('.')[0].replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return (neg ? '-' : '') + grouped + '.' + fixed.split('.')[1]
}

/** 138****5721（契约 §10.3：只展示脱敏号，动作走拨号） */
function maskPhone(p) {
  if (!p || p.length < 7) return p || ''
  return p.slice(0, 3) + ' **** ' + p.slice(-4)
}

/** ISO/`2026-10-26 12:00:00` → 人话 */
function timeHuman(s) {
  if (!s) return ''
  const d = new Date(String(s).replace(' ', 'T'))
  if (Number.isNaN(d.getTime())) return String(s)
  const now = new Date()
  const diffMs = now - d
  const oneMin = 60 * 1000
  const oneHour = 60 * oneMin
  const oneDay = 24 * oneHour
  if (diffMs < oneMin) return '刚刚'
  if (diffMs < oneHour) return Math.floor(diffMs / oneMin) + ' 分钟前'
  if (diffMs < oneDay) return Math.floor(diffMs / oneHour) + ' 小时前'
  if (diffMs < 2 * oneDay) return '昨天'
  if (d.getFullYear() === now.getFullYear()) {
    return `${d.getMonth() + 1} 月 ${d.getDate()} 日`
  }
  return `${d.getFullYear()} 年 ${d.getMonth() + 1} 月 ${d.getDate()} 日`
}

/** 剩余毫秒 → 「2 天 23 小时」/「28 分 41 秒」（禁止无单位裸数字） */
function remainHuman(ms) {
  if (ms <= 0) return '已超时'
  const s = Math.floor(ms / 1000)
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  if (d > 0) return `${d} 天 ${h} 小时`
  if (h > 0) return `${h} 小时 ${m} 分`
  if (m > 0) return `${m} 分 ${sec} 秒`
  return `${sec} 秒`
}

module.exports = { money, money2, maskPhone, timeHuman, remainHuman }
