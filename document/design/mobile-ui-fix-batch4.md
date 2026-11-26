# 第四批 UI 修复：P05 商品详情 + P06 确认订单

基准：`document/design/mobile-ui-audit-batchA.md` 144–205 行（P05 表 26 条、P06 表 21 条）。
换算：小程序 1rpx = 0.5px。改动范围仅 `pages/product-detail/`、`pages/order-confirm/`（另为 `utils/fmt.js` 增补 `money2` 千分位格式化，纯新增不改既有函数）。`custom-tab-bar/`、`app.json`、`app.wxss` 未触碰。

---

## P05 商品详情

### P0 修复

| # | 设计稿规格 | 改后实现 |
|---|---|---|
| P0-1 分享入口重复 + 浮动返回钮 | 分享在原生导航栏右侧；底部只有「收藏 + 立即购买」 | 删除画廊浮动返回钮（`.gallery-back` / `goBack`，grep 确认仅本页使用）与底部分享 ghost 按钮（`.share-btn` / `onShare` 绑定）。分享走 `onShareAppMessage`（保留）+ 右上角胶囊菜单，转发计数接口无原生挂载点故省略。底部操作栏 = 收藏 + 立即购买 |
| P0-2 价格信息白卡缺失 | `.pblock{#fff; radius:16px; padding:16px}` 包住价格/标题/stats/tags/担保条 | 新增 `.pblock{background:var(--card); border-radius:var(--r); padding:32rpx}`，价格行、标题、stats、标签行、AI 价格参考、担保条全部收进同一张白卡；担保条为卡内最后元素 `margin-top:24rpx`，自身保留 `--soft` 底 |
| P0-3 举报卡片缺失 | 白卡 `padding:14px` 两端对齐 | 新增 `.report`：`padding:28rpx` 白卡，左「商品信息不实、疑似违禁品？」22rpx `--hint`，右「举报该商品 ›」22rpx `--primary-deep`，点击 `onReport` → `wx.showModal` 确认后尝试 `wx.openCustomerServiceChat`（失败 toast 兜底） |

### P1 / P2 修复

| # | 设计稿规格 | 改后实现 |
|---|---|---|
| 主价 | 26px `--ink` | `.pblock .price-lg{font-size:52rpx; color:var(--ink)}`（原 48rpx / `--primary-deep`） |
| 「卖家购入价」 | 11px 普通说明文字，无删除线 | 新 `.orig-hint`（22rpx `--hint`），替换全局 `.strike`（带删除线），不再用删除线类 |
| 商品标题 | 17px / 500 | `.detail-title` 覆写字重 500（`.h2` 全局本就 500，加显式保险） |
| 卖家卡 | padding 14px | 移除 `card-tight` 覆写，用 `.card` 默认 28rpx |
| 卖家头像 | 44px / 15px 字 | 88rpx / 36rpx |
| 卖家名 | 14px / 500 | 28rpx / 500（原本 500 不变，经复核与表 11 行一致） |
| 卖家副信息 | 「学院 · 已成交 N 笔 · 楼栋」 | `buildSellerMeta()` 拼接 `seller.college/soldCount/building`，缺段省略；全缺回落学校名 |
| 卖家行箭头 | `.chev` 16×16 | 新增 `.seller-chev`（icon-right 32rpx `--hint`），整卡 `bindtap="goSeller"` |
| 「商品描述」标题 | 15px/500，margin-bottom 10px | 30rpx / 500 / 20rpx |
| 描述正文 | 14px | 28rpx（原 27rpx） |
| 描述 kv label | 13px `--sub` | `.kv-k` 26rpx / `--sub`（原 24rpx / `--hint`） |
| 「发布者」文案 | 「北京大学 · 学生自选学校」 | 补全为「{{p.school.name}} · 学生自选学校」 |
| 相似闲置标题 | 15px/500 + 右「更多 ›」12px `--sub` | `.sim-title` 30rpx/500；新增 `.sim-more` 24rpx `--sub`，点击 `goCategory` 跳本商品分类页 |
| 相似卡金额色 | `--ink` | `.sim .price{color:var(--ink)}` |
| 收藏钮 | 52×48px / 10px 字 | `.favbtn` 补 `height:96rpx`，字号 19→20rpx |
| 主按钮 | 48px | 全局 `.btn` 已是 96rpx，无需覆写 |
| 底部占位 | 栏高 ≈ 64px | holder 140→136rpx（=64px，减 2px 偏差） |
| 标签行/担保条/Stats 间距 | 与设计稿对齐 | stats margin-top 14→16rpx；trust gap 14→16rpx、文案 23→24rpx |
| 页面级 `.tag` 覆盖 | 不得破坏全局 40rpx 胶囊 | 本页 wxss 无任何 `.tag` 定义（已 grep 复核），全局第一批口径生效 |

---

## P06 确认订单

### P0 修复

| # | 设计稿规格 | 改后实现 |
|---|---|---|
| P0-1 区块顺序 | 摘要 → 交付 → 联系 → 金额 → 支付 → 安全提示 | WXML 按此顺序重排，每区配 `.sect + .h3` 标题（原「联系在交付前」，交付/联系颠倒已纠正） |
| P0-2 支付方式缺失 | `.payrow{gap:10px; padding:14px}` | 新增白卡：微信图标 52×52rpx（radius 14rpx、底 `#07C160`、「微」字）+「微信支付」28rpx +「零钱、银行卡均可」22rpx hint + 右侧 radio 40×40rpx 主色实底 + 14rpx 白点 |
| P0-3 安全提示缺失 | `padding:12px; radius:12px; margin-top:12px` 11px/1.6 | 新增 `.notice`：24rpx padding / 24rpx radius / 24rpx margin-top，22rpx/1.6 `--hint`，文案「平台不会以任何理由要求你转账到私人账户。货款由平台保管，确认收货后才结算给卖家。」 |
| P0-4 交付方式改单选卡 | 唯一方式单选卡，非两选一 | 删除「面交/校内代送」chips 与 `onDelivery` 切换逻辑；新单选卡：白卡 28rpx padding、radio 40rpx（未选 `inset 0 0 0 3rpx --line-strong`、选中主色实底 + 14rpx 白点）、「校内当面交付」28rpx、说明 22rpx `--hint`「和卖家约时间地点，当面验货后再确认收货」、右侧 `tag-primary`「本期唯一方式」。JS 保留 `deliveryType: 'MEET'` 并继续随 payload 传 `deliveryType` / `meetPlace`，后端契约不破坏 |
| P0-5 底部缺「实付」区 | 左 flex:1「实付」+ 20px 金额；右按钮 min-width:140px | 底部操作栏改为左侧 `.grow`（hint「实付」+ `.price` 40rpx）+ 右侧 `.submit-btn{min-width:280rpx}`，按钮文案「提交订单」（删「提交并支付 ¥xxx」） |

### P1 / P2 修复

| # | 设计稿规格 | 改后实现 |
|---|---|---|
| 约见地点 | 独立字段「约见地点 *」/「校内具体位置」 | 从交付卡移入联系卡，加 `flabel`（带必填星号），校验文案同步改「填写约见地点」 |
| 给卖家留言 | `flabel` + 右 hint「选填」+ 占位「比如：晚上 7 点方便吗」 | 新增字段与 `onNote`；后端无留言字段，暂不入 payload（见缺接口登记） |
| 输入框字号 | 16px 硬规则 | 页面级无 `.input` 覆写（grep 复核），全局 32rpx 生效 |
| `.field` / `.flabel` | `padding:14px 0`；13px/400 | 全局第一批口径 28rpx/26rpx/400 生效，本页无覆写 |
| 金额明细卡 | `padding:8px 14px 14px` | `.feecard{padding:16rpx 28rpx 28rpx}` |
| 「需付」 | 「你需支付」 | 文案已改 |
| 服务费行 | 主行「平台服务费」+ ¥0.00，副行「由卖家承担」 | 拆两层：主行 kv + 副行 `.fee-sub` 22rpx `--hint` |
| 金额格式 | ¥1,980.00 千分位 | `fmt.js` 新增 `money2()`（两位小数+千分位），`priceText/feeText/settleText` 全走 `fmt.money2`，页面不手拼 |
| 摘要数量 | 价格与「x1」同行两端对齐 | 新增 `cpricerow`（row-between）+「x1」hint |
| 摘要缩略图 | 76px | 160→152rpx |
| 摘要副信息 | 「9 成新 · 学校 · 楼栋」 | `metaText` 拼接 `condText/schoolName/building`，缺段省略；全缺回落 sellerName |
| 摘要标题 | 13px/1.5 | 28→26rpx |
| 首卡上边距 | 摘要紧贴导航 | 摘要卡不再挂 `.sect`（去掉 40rpx 顶距） |
| 提交态 | 置灰 + 14px 转圈 +「正在提交订单…」，禁用点击 | 删 `bindtap="{{submitting ? '' : 'submit'}}"` 动态事件名，改静态 `bindtap="submit"` + 方法内 `if (this.data.submitting) return`；按钮加 `.disabled`、`.submit-spin`（28rpx 转圈）、文案「正在提交订单…」 |
| 手机号 placeholder | 「仅本次交易的对方可见」 | placeholder 恢复设计稿文案（fl-hint 移除） |

---

## 缺字段 / 缺接口省略清单（未编造数据）

| 项 | 处理 |
|---|---|
| 卖家「学院」`college`、「楼栋`building`」字段 | 接口无该字段 → 副信息缺段自动省略，只拼已有（`已成交 N 笔`） |
| 卖家主页页面 | 无独立页面 → `.seller-card` 点击 toast「卖家主页建设中」占位（此处已登记） |
| 举报上报接口 | 无举报端点 → 弹确认后走 `wx.openCustomerServiceChat`，失败 toast 兜底 |
| 「给卖家留言」payload 字段 | `/orders` 契约无 note 字段 → UI 已加、输入值留存 `data.note`，暂不随单提交（JS 内 `NOTE_FIELD` 开关位，接口就绪后一行接入） |
| 摘要副信息「成色/楼栋」 | `condText`/`building` 缺时省略段；全缺回落 `sellerName` |
| 详情页转发计数 | 原按钮点击上报 `/share`，原生分享无点击钩子 → 该上报省略 |
| 设计稿 kv「可见面时间」 | 接口无此字段 → 该行省略（现有「交付方式/交易地点/发布者」三行保留） |

## 产物

- `miniprogram/pages/product-detail/index.{wxml,wxss,js}`
- `miniprogram/pages/order-confirm/index.{wxml,wxss,js}`
- `miniprogram/utils/fmt.js`（新增 `money2` 导出）

## 自检

`python3 tools/selfcheck.py` → 页面 24 · tabBar 5 · **错误 0**（P05、P06 各跑一次，两页完成后终跑一次，均 0 错误）。未 git commit。
