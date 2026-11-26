# UI 修复第二批 · 交易主链路（P07 / P08 / P10）

> 范围：仅 `pages/pay-result/`、`pages/my-orders/`、`pages/order-detail/` 三个目录。
> **未改** `custom-tab-bar/`、`app.json`、`app.wxss`、`utils/`。
> 规格来源：`mobile-ui-audit-batchA.md`（P07 209–239、P08 242–266）、`mobile-ui-audit-batchB.md`（P09/P10 22–63）+ `design/p07-pay-success.html`、`p07b-pay-fail.html`、`p08-my-orders.html`、`p10-order-detail-seller.html`。
> 换算：设计 1px = 2rpx。自检：`自检 页面 24 · tabBar 5 · 错误 0`，三个 js 均 `node --check` 通过。

## 交付顺序与回退单位

按「页面」为单位交付，每页独立可回退：

| 页 | 改动文件 | 自检 |
|---|---|---|
| P07 pay-result | `index.wxml`（整页重建）、`index.wxss`（整页重建）、`index.js`（重建） | ✅ 0 错误 |
| P08 my-orders | `index.wxml`、`index.wxss`、`index.js` | ✅ 0 错误 |
| P10 order-detail | `index.wxml`（局部）、`index.wxss`（追加）、`index.js`（映射修正） | ✅ 0 错误 |

---

# 一、P07 支付结果页（`pages/pay-result/`）

## 1.1 成功态（`design/p07-pay-success.html`）

| # | 区块 | 设计稿规格 | 改后实现 |
|---|---|---|---|
| 1 | 页面顶部间距 | `.result{padding:34px 0 8px}` | `.result{padding:68rpx 0 16rpx}`（旧 `padding-top:120rpx`=60px，多 26px） |
| 2 | 结果徽章 | `64×64px` 圆、`--success-soft` 底、内嵌 `30×30px` 对勾（`stroke:--success`）、`margin:0 auto 16px` | `.badge` 128rpx 圆 + `.badge-ok` 软绿底 + `.mk-icon.icon-check` 60rpx（`color:--success`）。**去 emoji** |
| 3 | 标题 | `.h1` 22px / 500 | 全局 `.h1`（44rpx / 500），旧实现是 18px |
| 4 | **金额** | 独立一行 `30px/500/--ink/tabular/-.6px`，`margin:10px 0 4px` | `.amount` **60rpx**/500/`--ink`/`-1.2rpx`，`margin:20rpx 0 8rpx`。旧实现把它塞进 13px 副文案（本页最严重降级，已改回主角） |
| 5 | 副文案 | 12px `--sub`「已通知卖家，请按约定时间当面交付」 | `.sub` 24rpx `--sub` |
| 6 | 订单信息卡 | 白卡 `padding:8px 14px`、`margin-top:20px`，4 行 `.kv`（商品/订单号 12px num/支付方式/卖家，末行 `padding-bottom:0`） | `.card.info-card` 16rpx 28rpx + `margin-top:40rpx`；`.kv:last-child{padding-bottom:0}`；单号 `.ono` 24rpx |
| 7 | 「接下来」步骤卡 | `.sect` 15px + `.steps` 白卡 `padding:4px 14px 14px`；步骤 `padding:12px 0; gap:12px`；序号 `19×19px` 圆（`--soft` 底 / `--primary-deep` 11px）；标题 13px；说明 11px `--hint`；步间 1px 竖线 `left:9px; top:-4px; height:12px` | `.steps` 8rpx 28rpx 28rpx；`.step` 24rpx 0 / gap 24rpx；`.step-no` 38rpx 圆 / 22rpx；`.step-t` 26rpx；`.step-d` 22rpx；`.step + .step::before` 2rpx×24rpx @ `left:18rpx; top:-8rpx` |
| 8 | 开启提醒条 | `.wantedbar` 但底改 `--soft-2`，`margin-top:16px`；13px `--primary-deep` + 11px `--sub` + 右侧 `tag-primary`「已开启」 | `.remindbar`（`--soft-2` / radius 28rpx / `padding:24rpx 28rpx` / `margin-top:32rpx`）+ 26rpx/22rpx + `.tag.tag-primary` |
| 9 | 底部按钮 | **横排** `gap:10px; margin-top:24px`，顺序 ghost「返回首页」→ 主色「查看订单」 | `.btns{display:flex;gap:20rpx;margin-top:48rpx}` + `.grow`。旧实现竖排且顺序颠倒 |
| 10 | 客服提示 | 11px `--hint` 居中，`margin-top:18px` | `.foot-hint` 22rpx / `margin-top:36rpx` |

## 1.2 未完成态（`design/p07b-pay-fail.html`）

| # | 区块 | 设计稿规格 | 改后实现 |
|---|---|---|---|
| 11 | 徽章 | `64×64px` 圆、`--warn-soft` 底、内嵌 `28×28px` 感叹号 `--warn` | `.badge-warn` + **纯 CSS 感叹号**（`.excl`：5×14rpx 竖条 + 6rpx 圆点，按 24→28px 比例换算）。不用 emoji、不用文字冒充图标 |
| 12 | 标题 / 副文案 | `.h1` 22px；12px `--sub`「你在微信支付页取消了付款，订单已为你保留」 | `.h1` + `.sub` 24rpx |
| 13 | 倒计时 pill | `inline-flex; gap:6px; --warn-soft 底; --warn 字; radius:999px; padding:7px 14px; 12px; tabular` + 14px 时钟图标 | `.countdown` `gap:12rpx / padding:14rpx 28rpx / radius:999rpx / 24rpx` + `icon-clock` 28rpx，文案「剩余 X自动关闭」（X 来自 `remainHuman`） |
| 14 | 商品摘要卡 | 白卡 `padding:14px; gap:12px; margin-top:20px`；缩略图 64px + 标题 13px clamp2 + 「订单 CM… · 同学」11px + 金额 16px | `.card.summary` 28rpx / gap 24rpx；`.sum-cover` 128rpx；`.sum-title` 26rpx clamp2；`.sum-meta` 22rpx；`.sum-price` 32rpx |
| 15 | 按钮 | 横排 ghost「查看订单」+ 主色「**重新支付**」 | `.btns-fail` + 文案已从「继续支付」改回「重新支付」 |
| 16 | 可能的原因卡 | 白卡 `padding:14px; margin-top:24px`；`.h3` 15px；3 条 12px/1.75 `--sub`；1px 分隔线；11px `--hint` 兜底说明 | `.card.reasons` 28rpx / `margin-top:48rpx`；`.reasons-p` 24rpx/1.75；`.divider` + `.reasons-hint` 22rpx |
| 17 | 区块顺序 | 结果区 → 商品摘要 → 按钮 → 可能的原因 | 与设计稿 HTML 实际顺序一致（指令里把「可能的原因」写在按钮前，设计稿原件是**按钮在前**，以设计稿为准） |

## 1.3 处理中态（设计稿无此态）

旧实现是 `⏳` emoji + 一行字。改为：中性 `.badge-wait`（`--soft` 底 + `icon-clock` 主色）+ 「正在确认支付结果…」+ 12px 副文案 + 两个兜底按钮（查看订单 / 重新支付）。

## 1.4 数据来源与兜底（P07）

| 位置 | 数据来源 | 说明 |
|---|---|---|
| 金额 / 商品 / 卖家 | `GET /orders/{orderNo}` 的 `amounts.totalAmount`、`product.title`、`counterparty.nickname + meetPlace` | **`pay-status` 只返回 `{paid, tradeStatus, payTime}`，不含订单对象**；旧实现读 `d.order`/`d.payStatus`/`d.expireAt` 全是 undefined，等于页面从未拿对过数据 |
| 支付结果 | `GET /orders/{orderNo}/pay-status` 的 `paid` / `tradeStatus` | `paid===true` → 成功；`tradeStatus==='CANCELED'` → 未完成（不轮询）。**超时不判失败**（第 3 轮修正，见第五节） |
| 倒计时 | Detail 的 `countdown.remainSec`（基准）+ 本地跳秒 | 不用本地时钟算差值（契约 §10.5，手机时间可改） |
| **「支付方式：微信支付」** | ⚠️ **静态兜底** | `OrderVO.Detail` 无支付方式字段 |
| **「开启提醒 / 已开启」** | ⚠️ **静态兜底** | 无提醒开关接口；刻意**不加点击**，避免假交互 |
| 三步文案 | 设计稿静态文案 | 无需接口 |

---

# 二、P08 我的订单（`pages/my-orders/`）

## 2.1 订单卡底部操作行（本批核心，P08 #1）

| 项 | 设计稿规格 | 改后实现 |
|---|---|---|
| `.ord-foot` | `padding-top:12px; margin-top:12px; 1px 上边框`，两端对齐 | `.ord-foot{display:flex;justify-content:space-between;gap:16rpx;padding-top:24rpx;margin-top:24rpx;border-top:1rpx solid var(--line)}` |
| 左侧金额 | 16px `--ink`，**卡底部左侧** | `.foot-price` 32rpx/500/`--ink`。旧实现 `.oprice` 在卡中部右侧且用 `--primary-deep`（位置+语义双重错） |
| 右侧按钮 | `height:32px; padding:0 12px; font-size:12px; radius:9px` | `.fbtn{height:64rpx;padding:0 24rpx;font-size:24rpx;border-radius:18rpx}` |
| 状态分支 | 待付款：取消订单+去支付；待交付：联系卖家+查看详情；待确认：确认收货；退款中：退款详情；已完成：找同款+查看详情 | JS `actionsOf(status, role)` 返回 `[{act,label,variant}]`，wxml 单循环渲染；variant 用 `ghost` / `ghost-green` / 主色（与设计稿一致） |
| 埋点冒泡 | — | 按钮用 `catchtap`，不会误触整卡的「进详情」 |

## 2.2 其余 P08 项

| # | 项 | 设计稿 | 改后 |
|---|---|---|---|
| 2 | 金额位置/颜色 | 底部左侧 16px `--ink` | 已移到 `.ord-foot` 左侧；退款中/已完成降为 `--hint`（设计稿同） |
| 3 | 倒计时 `.tip` | `flex; gap:6px; margin-top:8px; 11px; --warn; tabular` + 13px 时钟；待确认态 `--sub`「剩 X 自动确认收货」 | `.tip` 12rpx/16rpx/22rpx + `icon-clock` 26rpx；`payExpire`→warn「剩余 X，超时自动关闭」，`autoConfirm`→`.sub-tip`「剩 X 自动确认收货」；每秒按 `setData` 路径只更新文案 |
| 4 | 买卖切换 `.seg` | 底 `#F6F1EE`、`padding:4px`、`gap:6px`、`radius:12px`；`.on` = **白底 + `--ink` + 500** | 页面级覆写：`.seg{background:#F6F1EE;padding:8rpx;gap:12rpx;border-radius:24rpx}`、`.seg .item.on{background:#fff;color:var(--ink);font-weight:500}`。旧实现是「白底 + 主色实底」反了 |
| 5 | 筛选文案 | 全部 / 待付款 / 待交付 / 待确认 / 已完成 / 退款（6 项） | `statusTabs` 6 项，值为**枚举名**（''/WAIT_PAY/WAIT_DELIVER/WAIT_CONFIRM/FINISHED/REFUNDING）。旧实现传数字 `0~5`，与后端 `parseStatusFilter` 不匹配 |
| 6 | 状态副文案 | 11px `--hint`，可两行 | `.ord-sub` 22rpx；`subText` = 昵称 + 状态尾巴，`subText2` 承载第二行 |
| 7 | 卡内边距 | `12px 14px` | `.ord{padding:24rpx 28rpx}` |
| 8 | 缩略图 | 72px | `.cover` 144rpx（旧 120rpx） |
| 9 | 标题 | 13px / 1.5 | `.ord-title` 26rpx / 1.5 clamp2 |
| 11 | 状态标签 | 20px 高 / 胶囊 / 10px | 用全局 `.tag`（第一批已改胶囊）+ 按枚举名映射 `tag-warn/info/primary/mute` |
| 12 | 筛选 chips 通栏 | `.chips{margin:0 -16px;padding:4px 16px 2px}` | `.chips-scroll{margin:16rpx -32rpx 0;padding:8rpx 32rpx 4rpx}`（负 margin 抵掉 `.page` 的 32rpx） |
| 15 | 卡片圆角/阴影 | 16px，无阴影 | 32rpx，无阴影 ✓ |
| 16 | 尾部文案 | 11px `--hint` 居中 `margin:6px 0 0`「没有更多订单了」 | `.list-end` 22rpx / `margin-top:12rpx`，文案改回「没有更多订单了」 |
| 17 | 空态 | 线性图标 48px + 14px `--ink` 主文案 + 12px 副文案 + 38px 主色按钮 | `icon-empty-box` 96rpx（去 emoji）+ `.empty-title`/`.empty-desc` + `.btn.btn-sm`「去逛逛 / 去发布」 |

## 2.3 数据兜底（P08）

| 位置 | 缺什么 | 兜底写法 |
|---|---|---|
| 副文案首行「孙同学 · 三教自提」 | `ListItem` 无 `meetPlace` | 昵称 + 状态尾巴（如「· 已通知卖家」），地点省略 |
| 退款中「卖家已同意 · 退款 ¥25.00 原路退回」 | `ListItem` 无 refund 摘要 | 静态「退款处理中」+ 第二行「预计 1–3 个工作日到账」 |
| 已完成「10 月 18 日完成」 | 无 `finishTime` | 用 `createdAt`（下单时间）+「完成」兜底，**语义有偏差，已在下方缺口清单登记** |
| 卖家视角按钮 | 无设计稿 | 按 `TradeEnums.actionsOf` 语义映射：待交付→联系买家+上传凭证；其余→查看详情 |
| 状态标签文案 | 服务端 `statusText` = 「待支付」 | 标签沿用服务端文案；仅筛选 chip 用设计稿的「待付款」 |
| 「联系卖家」「退款详情」的落地 | 无独立退款详情页 | 统一进订单详情（详情内有退款摘要卡） |

---

# 三、P10 卖家态订单详情（`pages/order-detail/`）

## 3.1 收款卡（P10 #19，本批 P0）

| 项 | 设计稿规格 | 改后实现 |
|---|---|---|
| 卡片 | `--soft` 底、`radius:16px; padding:16px; margin-top:12px` | `.money{background:var(--soft);border-radius:32rpx;padding:32rpx;margin-top:24rpx}` |
| 小标签 | 11px `--sub`「买家确认后你将收到」 | `.money-label` 22rpx `--sub` |
| 大字 | **24px / 500 / `--primary-deep`** + tabular + `-.5px` | `.money-big` **48rpx**/500/`--primary-deep`/`-1rpx` |
| 说明 | 11px `--sub`「商品金额 ¥420.00 − 平台服务费 ¥8.40（费率 2%）。超过 48 小时未收到可点「我的收入」重新发起结算。」 | `.money-note` 22rpx `--sub`/1.6，金额走 `o.totalText` / `o.feeText` |
| 渲染条件 | 仅卖家 | `wx:if="{{role === 'SELLER' && o.settleText}}"`（买家侧 `settleAmount` 恒为 null，天然不渲染） |

## 3.2 服务费与合计（P10 #20 / #21）

| 项 | 旧 | 新 |
|---|---|---|
| 服务费行 | 「平台服务费（2%）」+ `.v` `--ink` + 半角 `-¥8.40` | 「平台服务费」+ `.v.fee-neg`（`--danger`）+ `− ¥8.40`（全角减号，与设计稿一致） |
| 合计行 | 「你到手」+ `.kv.total` 19px `--ink` | **「应结算金额」+ `.v.settle` 36rpx `--primary-deep`** |
| 买家侧合计 | 「实付」 | 「实付金额」（P09 #14 文案补齐） |

## 3.3 明确未做（按指示）

- **REMIND「提醒买家确认」按钮不做**：后端 `TradeEnums.actionsOf` 无该分支（跨端缺口 C1），前端加了会点了没反应。

## 3.4 为让收款卡有数据而必须修的数据映射（同文件内）

旧实现按「扁平字段 + 数字状态」取值，与真实接口（嵌套 + 枚举名字符串）不符，导致 `statusText`/价格/凭证**全是空**，收款卡也就无从渲染。本批一并修正（仅在 `pages/order-detail/index.js` 内）：

| 项 | 旧 | 新 |
|---|---|---|
| 状态 | `TRADE_STATUS[o.tradeStatus]`（数字 key，恒 undefined） | 直接用服务端 `statusText`；`tradeStatus` 按枚举名字符串比较 |
| 金额 | `o.totalAmount` / `o.platformFee` / `o.settleAmount` | `o.amounts.*` |
| 商品 | `o.productTitle` / `o.cover` | `o.product.title` / `o.product.cover`（映射回原名，wxml 改动最小） |
| 凭证 | `o.proofImages` / `o.proofNote`（无此字段） | `o.proof.images`；`proofNote` 是死绑定 → 换成真实存在的**交付时间** `proof.deliverAt` |
| 退款 | `o.refundNo/refundAmount`（顶层） | `o.refund.{refundNo,amount,statusText}` |
| 联系方式 | `o.peerPhone/contactPhone`（恒 undefined，联系卡永不显示） | `o.contact.{name,phone,phoneTail}`；详情接口返回的**已是脱敏号**，不再二次 `maskPhone` |
| 倒计时 | `o.payExpireAt` / `o.confirmExpireAt`（无此字段） | `o.countdown.{field,remainSec}`，服务端 remainSec 基准跳秒 |
| 操作条分支 | `REFUND` / `AGREE_REFUND` / `REJECT_REFUND`（枚举里不存在 → 按钮永不渲染） | 真实枚举：`PAY / CANCEL / VIEW_CONTACT / UPLOAD_PROOF / CONFIRM / APPLY_REFUND / VIEW_REFUND / HANDLE_REFUND`，并补 `onViewContact`（O07 取号+留痕）、`onViewRefund`（退款摘要弹层）、`onHandleRefund`（同意/拒绝 ActionSheet） |
| 视角 | 只看 URL 参数 | 以服务端返回的 `role`（BUY/SELL）为准 |

---

# 四、只能静态兜底 / 跨端缺口（请拿去和后端对）

| # | 位置 | 缺什么 | 现在怎么顶的 | 影响 |
|---|---|---|---|---|
| 1 | P07 订单信息卡「支付方式」 | `OrderVO.Detail` 无支付方式字段 | 静态「微信支付」 | 若将来接入其他支付渠道会失真 |
| 2 | P07「开启提醒 / 已开启」 | 无提醒开关接口 | 静态展示、不可点 | 用户以为已开启，实际无开关；**建议要么给接口要么删掉这块** |
| 3 | P07/P10 倒计时起点 | `pay-status` 不返回 `expireAt`，靠 Detail 的 `countdown.remainSec` | 一次取基准本地跳秒 | 长时间停留后台再回前台可能有秒级偏差 |
| 4 | P08 副文案地点 | `ListItem` 无 `meetPlace` | 省略地点 | 设计稿「孙同学 · 三教自提」为「孙同学」 |
| 5 | P08 退款卡摘要 | `ListItem` 无 refund 摘要 | 静态「退款处理中 / 预计 1–3 个工作日到账」 | 看不到退款金额与原路退回信息 |
| 6 | P08 已完成时间 | 无 `finishTime` | 用 `createdAt` + 「完成」 | **语义偏差**：显示的是下单时间 |
| 7 | P10 订单信息 | 无 `payTime`（「买家付款」「支付时间」） | 未渲染该行 | 售后举证少一条；`OrderDetailRow.payTime` 有值，建议补进 VO |
| 8 | P10 凭证说明正文 | 无 proof note 字段 | 用交付时间替代（原 `proofNote` 是死绑定） | 设计稿的「放在 28 号楼快递柜，取件码 8821」无处可取 |
| 9 | P10 费率 2% | 无费字段 | 静态「费率 2%」 | 改费率要改前端 |
| 10 | P10 卖家提醒按钮 | 无 `REMIND` action（C1） | **不做** | 卖家「待确认」态只能看不能催 |
| 11 | P08 状态标签文案 | 服务端「待支付」vs 设计「待付款」 | 标签用服务端文案 | 与筛选 chip 文案不完全一致，建议后端统一 |
| 12 | **`order-confirm` 跳转拼错**（不在本批范围） | `pages/order-confirm/index.js:100-101` 写的是 `` `${route.resolvePayRoute(no)}?status=SUCCESS` ``，而 `resolvePayRoute` 已带 `?orderNo=`，真机得到 `...?orderNo=X?status=SUCCESS` | 我在 `pay-result` 里做了**入口净化**（按 `?` 切分并正则取 status），两种拼法都能正确工作 | 根源仍建议改 order-confirm 那 2 行（`&status=`）；本批未越界修改 |

## 未纳入本批、仍待修的（同页面内）

- P09 买家态：状态卡进度条 `.flow`（4 段）、去掉重复状态 tag、`.hero` 内边距、联系卡 44px 头像 + 15px 号码 + 「拨打电话」pill、商品卡价格与 meta 顺序、底部资金不可逆提示 `.note`、操作栏按钮 48px + ghost。
- P10 其余：「拨打电话」pill（仍用文字态）、卖家商品缩略图 68px、卖家订单信息 3 行（依赖缺口 #7）；凭证时间已以独立一行「交付时间 X」呈现（未做成设计稿的标题右侧时间）。
- `pages/messages` 的 `.seg` 仍是全局旧样式（第一批 G8 未分配），本批只在 my-orders 做了页面级覆写。

---

# 五、复核回修（第 3 轮，QA 复核后）

> 依据：QA 复核（数据映射/枚举对齐已通过，5 个 P1「看起来好了、一用就废」+ 3 个 P2）。
> 改动仍限三个目录，未碰 `custom-tab-bar/`、`app.json`、`app.wxss`。

## 1. 支付成功被误判为用户取消（P1，最严重）— 已改

| 项 | 旧 | 新 |
|---|---|---|
| 判定 | 轮询 6 秒（3 次 × 2s）没查到 `paid` 就翻 FAIL 并 `clearInterval` | **任何超时都不会自动翻失败**；只有 `paid===true` → 成功，`tradeStatus==='CANCELED'` → 失败，`入口 status=FAIL` → 失败 |
| 入口 SUCCESS | 被丢弃，照样会翻失败 | 一律停在「正在确认」，永不进「你取消了付款」 |
| 轮询节奏 | 固定 2s + 6s 后彻底停 | 0–30s 每 **3s** → 30–60s 每 **10s** → 60s 后每 **30s**，**只降频不停止**；`onShow` 重新进页会重新计时 |
| 长等待文案 | 无 | 60s 后切「支付结果确认中」+「请稍后在「我的订单」查看结果，无需重复支付」 |
| 失败文案 | 一律「你在微信支付页取消了付款」 | 按 `failReason` 区分：`CANCELED`（用户取消）/ `CLOSED`（超时关单，「订单已关闭，超时未支付」）。`CLOSED` 时**隐藏「重新支付」**（后端对已关单返回 3003） |

**对 QA 结论的一处修正**：指令写「后端明确返回 `CANCELED` / `paid=false` 时才进失败态」——`paid=false` 不能作为失败依据。`PayStatusResult.boolean paid` 的语义是「是否已支付」，未支付订单每次轮询都返回 `paid=false`（`OrderService.payStatus` 用 `payStatus == PAID` 计算），若按它判失败，第一轮就会误判成「支付未完成」。故只保留 `tradeStatus==='CANCELED'` 这一个服务端明确信号。

## 2. 拨号打不通（P1）— 已改

`onCall` 把详情接口返回的**脱敏号**（`138****8000`）直接喂给 `wx.makePhoneCall`，必然失败。已删除 `onCall`，联系卡整卡 `bindtap` 改为 `onViewContact`（走 O07 `POST /orders/{no}/view-contact` 取完整号 → 弹层展示 → 确认后拨号，留痕符合契约）。

## 3. 拒绝退款必 400（P1）— 已改

后端 `RefundRequest.Reject.rejectReason` 是 `@NotBlank @Size(max=300)`，旧实现不带 body 必然 400。
改为 `wx.showModal({ editable: true, placeholderText: … })` 让卖家填理由：
- 用户取消或理由为空 → **不发请求**，提示「请填写拒绝理由」
- 超过 300 字 → 提示，不发请求
- 通过 `api.post('/refunds/{no}/reject', { rejectReason })` 提交

## 4. 收款卡在错的状态下显示（P1）— 已改

| 项 | 旧 | 新 |
|---|---|---|
| 渲染条件 | `role === 'SELLER' && settleText`（已取消/已退款也显示「买家确认后你将收到」） | `role === 'SELLER' && settleAmount != null && tradeStatus ∈ {WAIT_CONFIRM, FINISHED}` |
| 文案 | 固定「买家确认后你将收到」 | `WAIT_CONFIRM`「买家确认后你将收到」；`FINISHED`「本次交易已结算」+ 说明改为「到账情况可在「我的收入」查看」 |

> 注：指令里的 `CONFIRMED_PENDING` / `COMPLETED` 在本仓不存在，实际枚举是 `WAIT_CONFIRM` / `FINISHED`（`TradeEnums.Status`），已按真实枚举实现。`WAIT_PAY` / `WAIT_DELIVER` 尚未到确认环节、`CANCELED` / `REFUNDING` / `REFUNDED` 这笔钱不会到账，一律不显示。

## 5. 详情加载失败整页空白（P1）— 已改

`catch` 分支补 `error: true`，wxml 插入错误态（`icon-refresh` 96rpx 60% 透明 + 「加载失败，请检查网络后重试」+ 「重新加载」按钮，`bindtap="retry"`），符合 p24 §3。`retry()` 重置 `error/loading` 后重拉。

## 6. `.chip.on` 选中态无视觉（P2）— 已改

页面级补 `.chip.on { background: var(--primary); color: #fff; box-shadow: none; font-weight: 500; }`（不动 `app.wxss`）。根因：全局只有 v2.0 命名 `.chip-on`，页面 wxml 输出的是 v1.1 写法 `chip on`。

## 7. 下单时间未格式化（P2）— 已改

`order-detail` 新增 `createdAtText = fmt.timeHuman(d.createdAt)`，wxml 渲染 `{{o.createdAtText}}`；与 `my-orders` 口径统一（`fmt.fmt` 的 `timeHuman` 输出「刚刚 / 3 小时前 / 10 月 24 日」）。

## 8. 请求失败被渲染成空态（P2）— 已改

`my-orders` 增加 `error` 态（`icon-refresh` + 文案 + 「重新加载」按钮）：
- 首屏失败 → 错误态（可重试）
- **已有内容时刷新失败 → 保持原列表**，既不显示错误页也不当「没有订单」
- 上拉翻页失败 → 静默保持现状
- `refresh()` 改为「有内容就不闪骨架」，避免 onShow 回来时列表跳动

## 收尾 4 点（第 4 轮，交付前最后清理）

| # | 项 | 改法 |
|---|---|---|
| 1 | 轮询泄漏（P2） | `scheduleNext()` 开头 `if (this._inactive) return`；`onHide`/`onUnload` 置 `_inactive=true`，`onShow` 复位 `false`。避免页面销毁后「在途请求的 .then 把定时器重新挂上」继续轮询 + 向已销毁页 setData |
| 2 | `error` 态守卫 | order-detail 改为 `wx:elif="{{error && !o}}"`：已有内容时某次刷新失败，不再把整页顶成错误态 |
| 3 | 失败集合补退款态 | `tradeStatus ∈ {REFUNDING, REFUNDED}` 归入失败态（`failReason='REFUNDED'`，文案「该订单已退款，无需再支付」），否则会永久停在「确认中」。`checkPayStatus` 与 `loadDetail` 两处同步 |
| 4 | 拒绝退款取消提示 | `showModal` 回调改为返回 `{ok, text}`：`cancel` → 静默返回；`confirm` 但内容为空 → 才提示「请填写拒绝理由」 |

## 第 3 / 4 轮自检

```
$ python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check pages/pay-result/index.js   → OK
$ node --check pages/my-orders/index.js    → OK
$ node --check pages/order-detail/index.js → OK
```

---

## 工作区最终自检（第 3 轮后）

```
$ cd miniprogram && python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check pages/pay-result/index.js && node --check pages/my-orders/index.js && node --check pages/order-detail/index.js
全部通过
```
