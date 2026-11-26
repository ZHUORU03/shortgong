#!/usr/bin/env node
/**
 * 字段契约门禁（S7-2）：wxml {{}} 绑定字段 vs 后端 VO record 字段 diff。
 *
 * 背景：S0 修复批次里抓出 23 处「前端绑定字段后端不存在」的错配
 *（totalSettled/outBillNo/favoritePrice/item.onSale...），全是页面渲染成空白/假数据，
 * 而且肉眼审不出来。本脚本把这类错配变成 CI 可拦截的硬错误。
 *
 * 用法：
 *   node tools/check-wxml-fields.js            # 全量检查
 *   node tools/check-wxml-fields.js pages/foo  # 只查某目录
 *
 * 机制（刻意保持零依赖、白名单驱动，不追求万能解析）：
 *   1. 收集 miniprogram/pages 下各 wxml 里 {{}} 的 item.x / w.x / o.x / summary.x 等绑定；
 *   2. 每个页面在 KNOWN 中登记「循环变量 → 后端 VO 字段全集」；
 *   3. 绑定字段不在 VO 字段集且不在该页 ALLOW 中 → 报错。
 *
 * 新页面接入：在 PAGES 里加一行映射即可；未登记的页面跳过（逐步覆盖）。
 * VO 字段从 server 的 record 定义同步（人工维护，改 VO 时顺手改这里——
 * 刻意不解析 Java：解析器的维护成本会超过收益，字段列表就十来行）。
 */
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const MP = path.join(ROOT, 'miniprogram')

// ---------------------------------------------------------------------------
// 页面 → 循环变量 → 字段白名单（= 后端 VO 的字段全集 + 页面 js setData 注入的派生字段）
// ---------------------------------------------------------------------------
const PAGES = {
  'pages/my-income': {
    item: [
      // SettlementVO.Card: billNo/orderNo/productTitle/totalAmount/platformFee/amount/status/statusText/packageInfo/expireAt/createdAt
      'billNo', 'orderNo', 'productTitle', 'totalAmount', 'platformFee', 'amount', 'status', 'statusText', 'packageInfo', 'expireAt', 'createdAt',
      // js decorate 注入
      'amountText', 'feeText', 'totalText', 'statusCls', 'timeText', 'id',
      // 页面本地数组复用 item 变量名：FILTERS（筛选 chips）与 categories（分类 chips）
      'key', 'label', 'name', 'id'
    ],
    summary: ['totalArrived', 'pendingAmount', 'waitConfirmCount', 'needSetupReceive']
  },
  'pages/my-listings': {
    item: [
      // ProductVO.MineItem: id/title/price/cover/status/statusText/viewCount/favoriteCount/actions/orderNo
      'id', 'title', 'price', 'cover', 'status', 'statusText', 'viewCount', 'favoriteCount', 'actions', 'orderNo',
      'priceText', 'statusCls', 'editable',
      // 页面本地数组复用 item 变量名：FILTERS（seg 筛选）
      'key', 'label'
    ]
  },
  'pages/favorites': {
    item: [
      // ProductVO.FavoriteItem: productId/title/price/priceOnFavorite/cover/status/condLevel/invalid/invalidReason/favoritedAt
      'productId', 'title', 'price', 'priceOnFavorite', 'cover', 'status', 'condLevel', 'invalid', 'invalidReason', 'favoritedAt',
      'priceText', 'condText', 'favPriceText', 'dropText', 'dropAmount', 'timeText'
    ]
  },
  'pages/messages': {
    item: [
      // MessageVO.Item: id/type/title/content/bizType/bizId/targetPath/isRead/createdAt
      'id', 'type', 'title', 'content', 'bizType', 'bizId', 'targetPath', 'isRead', 'createdAt',
      'timeText',
      // js decorate 注入（p15 视图装饰）：类型图标块与动作链接
      'typeCls', 'typeIcon', 'actionText', 'typeText',
      // 页面本地数组复用 item 变量名：types（顶部分类 seg）
      'id', 'name'
    ]
  },
  'pages/wanted': {
    item: [
      // WantedVO.Card: id/title/budgetMin/budgetMax/categoryName/condText/publishAt/remainDays/isMine
      'id', 'title', 'budgetMin', 'budgetMax', 'categoryName', 'condText', 'publishAt', 'remainDays', 'isMine',
      'budgetText', 'timeText', 'description', 'isSkill',
      // 页面本地数组复用 item 变量名：categories（分类 chips）
      'id', 'name'
    ]
  },
  'pages/wanted-detail': {
    w: [
      // WantedVO.Detail 全集
      'id', 'title', 'description', 'budgetMin', 'budgetMax', 'categoryId', 'categoryName', 'condLevel', 'condText',
      'deliveryType', 'status', 'statusText', 'expireAt', 'remainDays', 'viewCount', 'contactCount', 'isMine',
      'publisher', 'canContact', 'contactTip', 'actions',
      'budgetText', 'timeText', 'isSkill', 'canRepublish'
    ],
    item: ['id', 'title', 'cover', 'price', 'priceText', 'condText', 'timeText', 'status']
  },
  'pages/refund-apply': {
    o: ['cover', 'productTitle', 'refundText']
  },
  'pages/alert-settings': {
    item: ['id', 'keyword', 'schoolId', 'targetId', 'name']   // Keyword / CategorySub 两个结构
  }
}

// 绑定表达式里允许出现、但不属于 VO 的上下文符号
const CONTEXT_OK = new Set(['true', 'false', 'null', 'undefined', 'index', 'wx', 'item', 'w', 'o', 'p', 'summary', 'filters', 'condFilters', 'priceFilters'])

// ---------------------------------------------------------------------------
let errors = 0
const only = process.argv[2]

for (const [pageKey, vars] of Object.entries(PAGES)) {
  if (only && !pageKey.includes(only)) continue
  const dir = path.join(MP, pageKey)
  const wxmlFile = path.join(dir, 'index.wxml')
  if (!fs.existsSync(wxmlFile)) continue

  const src = fs.readFileSync(wxmlFile, 'utf-8')
  // 抓所有 {{...}} 表达式
  const exprs = [...src.matchAll(/\{\{([\s\S]*?)\}\}/g)].map(m => m[1])

  for (const expr of exprs) {
    // 只关心「变量.字段」形态的绑定（wx:if 三元里的也算）
    const refs = [...expr.matchAll(/\b(item|w|o|summary)\.([a-zA-Z_][a-zA-Z0-9_]*)/g)]
    for (const [, varName, field] of refs) {
      const allow = vars[varName]
      if (!allow) continue                        // 未登记的循环变量跳过
      if (allow.includes(field)) continue         // 白名单命中
      // 判断/方法调用不算字段绑定（如 item.actions.indexOf —— 只取 actions 已命中）
      errors++
      console.error(`✗ ${pageKey}/index.wxml: {{${expr.trim().slice(0, 60)}}} 里的 \`${varName}.${field}\` 不在后端 VO / js 派生字段白名单`)
    }
  }
}

if (errors > 0) {
  console.error(`\n字段契约检查失败：${errors} 处。`)
  console.error('若确为合法字段：检查后端 VO 是否真的下发；确认后在 tools/check-wxml-fields.js 的对应 PAGES 白名单补录。')
  process.exit(1)
}
console.log('字段契约检查通过 ✓（wxml 绑定 vs 后端 VO 白名单，' + Object.keys(PAGES).length + ' 页已覆盖）')
