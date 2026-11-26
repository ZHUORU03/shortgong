# 第二批修复复核

> 复核人：严过关（QA）｜方式：只读复核（未改任何源码）
> 基准：`mobile-ui-audit-batchA.md`（P07 209–239 / P08 242–266）、`mobile-ui-audit-batchB.md`（P09/P10 22–63）、`design/p07-pay-success.html`、`p07b-pay-fail.html`、`p08-my-orders.html`、`p10-order-detail-seller.html` + `design/assets/app.css`
> 换算：设计 1px = 2rpx｜服务端契约：`OrderController` / `PayService` / `OrderService` / `OrderVO` / `PayVO` / `TradeEnums` / `RefundController`

## 结论

**主体可交付，但有 5 个 P1 必须先修。**

三页的「结构性重建」是真到位：P07 六个缺失区块全部补回、金额回到主角位；P08 卡脚操作行 5 个状态分支**与设计稿逐字一一对应、无串位**；P10 收款卡的**数据链路是通的**（`settleAmount` 在 DB 为 `NOT NULL` 且下单即写入，不是「渲染了但没数」）。

但存在 4 处「界面看起来对了、点下去不是那回事 / 说错话」：P07 支付成功后 6 秒查不到 `paid` 就断言「你在微信支付页取消了付款」并**停止轮询**；P10 联系卡拿**脱敏号去拨号**（必失败）；卖家拒绝退款**不带 `rejectReason`**（后端必 400）；卖家收款卡在已取消/已退款订单上仍然说「买家确认后你将收到」。

| 项 | 结果 |
|---|---|
| 数据映射与枚举 | 4 项核完：3 ✅ 正确、1 ⚠️ 逻辑缺陷（P07 判负） |
| 区块落地 | P07 16/16 ✅、P08 4/5 ✅（chip 选中态 ❌）、P10 3/3 ✅ |
| 回归 | 越界 0、`selfcheck` 0 错误、`node --check` 3/3、死绑定 0 |
| 必须先修 | P1 × 5、P2 × 4 |

---

## 一、数据映射与枚举（逐条）

### 1.1 P07 支付结果 —— 接口路径 ✅、判负逻辑 ⚠️

| # | 核查点 | 结论 | 证据 |
|---|---|---|---|
| a | 接口路径与参数 | ✅ | `GET /orders/{orderNo}/pay-status`（`OrderController.java:90`）、`GET /orders/{orderNo}`（:74）、`POST /orders/{orderNo}/prepay`（:82）。前端 `index.js:74/100/151` 三条路径与拼法完全一致，无多余参数 |
| b | 旧实现确实全错 | ✅ 工程师自述属实 | `PayVO.PayStatusResult(paid, tradeStatus, payTime)`（`PayVO.java:56`）只有三个字段，`d.order / d.payStatus / d.expireAt` 必然 `undefined` |
| c | `tradeStatus` 取值形态 | ✅ | `PayService.java:167/171` 返回 `TradeEnums.Status.name()`（如 `CANCELED`），故 `d.tradeStatus === 'CANCELED'` 判定有效，不会因「数字 vs 字符串」失效 |
| d | 分支覆盖 | ✅ 4 种态齐全 | `paid===true`→SUCCESS；`CANCELED`→FAIL（停轮询）；未支付累计 3 次→FAIL；其余→`PAYING` 处理中态（设计稿无此态，用线性 `icon-clock` 兜底，无 emoji） |
| e | 拿不到详情会不会白屏 | ✅ 不会白屏，但 ⚠️ 金额缺位 | 成功态 `wx:if="{{order}}"` 包住了金额与信息卡，`pay-status` 独立于详情，标题/副文案照常渲染。**但**详情失败时「金额」这一 P0 主角整块消失，且无占位/重试（见四 · P2-2） |
| f | 倒计时基准 | ✅ | 只用 `d.countdown.remainSec`（`OrderVO.CountdownDetail`，`field` 与 `TradeEnums.CountdownField.PAY_EXPIRE("payExpire")` 逐字一致），本地 `setInterval` 每秒用 `_expire - Date.now()` 递减（`index.js:128-144`），**不用本地时钟反推绝对时间**，符合契约 §1.6/§10.5；`fmt.remainHuman` 输出「28 分 41 秒」带单位 |
| g | **判负逻辑** | ⚠️ **缺陷** | `MAX_POLLS=3`≈6 秒内未见 `paid` 即置 FAIL 并 `clearTimers()`。而 `order-confirm` 支付成功跳过来带的是 `?status=SUCCESS`（`order-confirm/index.js:101`），该值**未被使用**：只要微信回调/查单慢于 6 秒，页面就显示「支付未完成 / **你在微信支付页取消了付款，订单已为你保留**」——文案与事实相反，且此后**不再轮询**，不会自愈（详见四 · P1-1） |
| h | 入口净化 | ✅ 有效 | `order-confirm` 拼出的 `...?orderNo=X?status=SUCCESS`（双 `?`）被 `index.js:32-40` 按 `?` 切分 + 正则取 status 处理，两种拼法都能取到正确 `orderNo`。根源 2 行仍未改（已声明不越界） |

### 1.2 P08 我的订单 —— 筛选值 ✅ 改对了

| # | 核查点 | 结论 | 证据 |
|---|---|---|---|
| a | 后端认什么值 | ✅ 枚举名，**不认数字** | `OrderService.parseStatusFilter`（:811-824）按 `WAIT_PAY/WAIT_DELIVER/WAIT_CONFIRM/FINISHED/REFUNDING` 匹配，`default -> throw paramInvalid("status 取值不合法")`。旧实现传 `0~5` 必然 400，工程师改动**必要且正确** |
| b | 6 项与后端一一对应 | ✅ 无漏项/错位 | `''`(全部)→空 ListOf；`WAIT_PAY`→[0]；`WAIT_DELIVER`→[1]；`WAIT_CONFIRM`→[2]；`FINISHED`→[3]；`REFUNDING`→[5,6]（含「已退款」，与设计稿「退款」单 tab 语义一致）。设计稿也只有 6 项，无 `CANCELED` 项 → 已取消订单只在「全部」可见，**前后端与设计稿三方自洽** |
| c | `role` 参数 | ✅ | `TradeEnums.Role.parse` 只接受 `BUY/SELL`，前端 `role: 'BUY'|'SELL'` 直传 ✓；`tradeStatus` 取 `status.name()` 字符串，前端按枚举名查表（旧代码用数字 key）✓ |
| d | 倒计时字段 | ✅ | `countdownOf`（:791）只在 `WAIT_PAY`/`WAIT_CONFIRM` 返回，`field` 分别为 `payExpire`/`autoConfirm`，其余为 `null`；前端 `payExpire`→`--warn`、其余→`.sub-tip`（`--sub`），与设计稿两色口径一致 ✓ |

### 1.3 P10 order-detail 操作分支 —— ✅ 与后端枚举**完全对齐**

`TradeEnums.Action` 全量 8 个值 vs `index.wxml:87-94` 8 个 `wx:elif`：

| 后端 `Action` | `actionsOf` 何时下发 | 前端分支 | 对齐 |
|---|---|---|---|
| `PAY` | WAIT_PAY + BUY | `goPay` | ✅ |
| `CANCEL` | WAIT_PAY + BUY | `onAction(cancel)` → `POST /orders/{no}/cancel` | ✅ |
| `VIEW_CONTACT` | 已支付且未终结（全角色） | `onViewContact` → `POST /orders/{no}/view-contact`（O07） | ✅ |
| `UPLOAD_PROOF` | WAIT_DELIVER + SELL | `goProof` | ✅ |
| `CONFIRM` | WAIT_CONFIRM + BUY | `onAction(confirm)` → `POST /orders/{no}/confirm` | ✅ |
| `APPLY_REFUND` | WAIT_CONFIRM + BUY | `goRefund` | ✅ |
| `VIEW_REFUND` | REFUNDING + BUY | `onViewRefund`（弹层承载摘要） | ✅ |
| `HANDLE_REFUND` | REFUNDING + SELL | `onHandleRefund` → ActionSheet | ✅ |

- **无「前端有分支但后端不下发」**：8 个分支的触发条件均能在 `actionsOf` 中找到对应组合。
- **无「后端下发但前端没分支」**：8 个枚举值 8 个分支，`Actions` 里没有第 9 个值。
- 工程师自述「旧实现的 `REFUND / AGREE_REFUND / REJECT_REFUND` 在枚举里不存在」——**属实**，`TradeEnums.Action` 无此三值，旧分支确为永不渲染的死分支。
- 未擅自新增 `REMIND`：`Action` 枚举无 `REMIND`，前端也无该按钮 ✅（跨端缺口 C1 保持沉默，未造假交互）。
- 次要 ⚠️：`HANDLE_REFUND` 的「拒绝退款」分支调 `POST /refunds/{no}/reject` **不带请求体**，而 `RefundRequest.Reject` 的 `rejectReason` 是 `@NotBlank` → 必 400（见 P1-3）。

### 1.4 P10 字段映射 —— ✅ 全部命中真实 VO 字段名

`OrderVO.Detail`(:153) 逐字段比对 `index.js:69-113`：

| 字段 | VO 真名 | 前端取值 | 结论 |
|---|---|---|---|
| 状态文案 | `statusText`（服务端已映射人话） | 直接用，不再查数字表 | ✅ |
| 状态码 | `tradeStatus` = `Status.name()` | 字符串比较 + `TAG_TYPE` 表 | ✅ |
| 视角 | **`role` = `Role.name()` 即 `BUY`/`SELL`**（不是 `BUYER`/`SELLER`） | `d.role === 'SELL' ? 'SELLER' : 'BUYER'` 先映射再用 | ✅ **这处最容易挂，改对了**；若直接写 `d.role==='SELLER'` 收款卡与卖家明细会永远不渲染 |
| 金额 | `amounts.{totalAmount,platformFee,settleAmount}` | `fmt.money` 三件套 | ✅ 无驼峰/下划线错位 |
| 商品 | `product.{title,cover,condText}` | `product.title/cover` | ✅ |
| 凭证 | `proof.{images,deliverAt}` | `o.proofImages` / `deliverAtText=fmt.timeHuman(deliverAt)` | ✅ 旧 `proofNote` 死绑定已移除 |
| 退款 | `refund.{refundNo,status,statusText,amount}` | 同名取值 | ✅ 旧顶层 `refundNo/refundAmount` 已纠 |
| 联系 | `contact.{name,phone,phoneTail}` | `peerName/peerPhone/phoneMasked` | ✅ 字段名对；`phone` 已是脱敏号（`OrderService:386` `substring(0,3)+"****"+substring(-4)`），前端不再二次 `maskPhone` ✓ |
| 倒计时 | `countdown.{field,remainSec,deadline}` | `remainSec` 基准 + 本地跳秒 | ✅ 旧 `payExpireAt/confirmExpireAt`（不存在）已纠 |

**收款卡有数据吗（本批最大风险点）**：`amounts.settleAmount` 仅卖家非 null（`OrderService:373`），来源 `ct_order.settle_amount` —— `schema.sql:141` 为 `NOT NULL`，且 `OrderService` 注释「下单时 `total_amount = price`、`settle_amount = price - fee`」、`OrderMapper` insert 显式写入 → **卖家任意状态下 `settleText` 都有值，收款卡会真的渲染，不是空壳** ✅。

---

## 二、区块落地（只列未落地/不符）

### P07 支付结果

- ✅ 徽章 128rpx 圆 + `--success-soft` / `--warn-soft` / `--soft` 三态底，对勾与感叹号均为**线性几何/CSS mask，无 emoji**（全页 0 emoji，仅注释里有 ⚠️ 符号）；未完成态感叹号用 `.excl-bar + .excl-dot` 纯 CSS 还原，非文字冒充图标
- ✅ 金额独立成行 60rpx/500/`--ink`/`-1.2rpx`/tabular（设计 30px、`margin:10px 0 4px` → 实现 `20rpx 0 8rpx`，逐值吻合）
- ✅ 4 行 kv（末行 `padding-bottom:0`）、3 步卡（竖线 `left:18rpx top:-8rpx` 对齐 19px 圆心）、提醒条（`--soft-2` + `tag-primary`「已开启」）
- ✅ 按钮**横排**、顺序 ghost「返回首页」→ 主色「查看订单」、`margin-top:48rpx`（=24px）
- ✅ 顶部 `68rpx`（=34px）、`.foot-hint` 22rpx/`margin-top:36rpx`（=18px）
- ✅ 未完成态：warn 徽章 / 倒计时 pill（`--warn-soft` + 999rpx + 时钟图标 + 24rpx）/ 商品摘要（128rpx 缩略图 = 64px）/ 可能原因卡 / 「重新支付」文案 / 区块顺序 `result→summary→按钮→原因` —— 与 `p07b-pay-fail.html` 实际顺序逐行一致
- ⚠️ 未完成态 `.sub` 缺设计稿的 `mt8`（16rpx），副文案紧贴 h1（8px 微差，P2）
- ❌ 成功态「金额」在详情接口失败时整块消失（无占位、无重试）

### P08 我的订单

- ✅ `.ord-foot`：左侧金额 32rpx/500/`--ink` **已从卡中部右侧移到底部左侧**（旧 `.oprice` 已删除，wxss 无残留）；右侧 `.fbtn` 64rpx 高 / 24rpx 字 / 18rpx 圆角（设计 32px/12px/9px 逐值对上）；`padding-top:24rpx; margin-top:24rpx; border-top:1rpx`
- ✅ **五种状态按钮分支全写且互不串位**（与 `p08-my-orders.html:71/95/122/143/163` 逐字核）：取消订单+去支付 / 联系卖家+查看详情(ghost-green) / 确认收货(主色) / 退款详情 / 找同款+查看详情；退款中与已完成金额降 `--hint` 也一致
- ✅ 按钮用 `catchtap`（wxml:63）确实阻止冒泡到整卡 `bindtap="goDetail"`
- ✅ `.seg` 已改「`#F6F1EE` 灰底 + 白块选中 + `--ink` + 500 + 微阴影」，尺寸 8rpx/12rpx/24rpx/18rpx 全对
- ✅ 缩略图 144rpx（=72px）；chips 负 margin `-32rpx` 抵 `.page` 的 32rpx 通栏 ✓；倒计时 `--warn` / `.sub-tip` 按 `field` 正确切换
- ❌ **筛选 chip 选中态没有任何视觉**：wxml:14 输出 `class="chip {{...?'on':''}}"`，但全局样式只定义了 `.chip-on`（`app.wxss:240`），**不存在 `.chip.on`**；设计稿 `app.css` 里是 `.chip.on{background:var(--primary);color:#fff}`。结果：点「待付款」列表变了，但 6 个 chip 长得完全一样，用户看不出当前筛选。（全局类名不匹配影响 my-orders/my-listings/wanted/refund-apply 四页，但 P08 属于本批范围，页面级补一条 `.chip.on` 即可，无需动 `app.wxss`）
- ⚠️ 「联系卖家」按钮文案与行为不符：`act==='contact'` → `openDetail(no)` 进详情，不是取号/拨号（详情页内有 `VIEW_CONTACT` 可补救，已声明）
- ⚠️ 卖家「待确认」态只有「查看详情」，后端 `actionsOf(WAIT_CONFIRM, SELL)` 实际下发 `VIEW_CONTACT`，列表层未给「联系买家」

### P10 卖家收款卡

- ✅ `.money`：`--soft` 底 / 32rpx 圆角 / 32rpx padding；`.money-label` 22rpx `--sub`；`.money-big` **48rpx(=24px)/500/`--primary-deep`/`-1rpx`（设计 `-.5px`）**/tabular；`.money-note` 22rpx `--sub`/1.6 且金额走 `o.totalText`/`o.feeText`（不是硬编码）
- ✅ 服务费行「平台服务费」+ `− ¥8.40`（**全角减号**，设计同）+ `.fee-neg` `--danger`；合计「应结算金额」36rpx(=18px)/`--primary-deep`
- ✅ 买家分支「平台服务费（由卖家承担）¥0.00」「实付金额」合规（未泄露卖家实收）
- ✅ **确认没有 REMIND 按钮**（无该 action、无该分支）
- ❌ 收款卡渲染条件只判 `role === 'SELLER' && o.settleText`：**已取消 / 已退款**的订单卖家打开详情，仍会看到「买家确认后你将收到 ¥411.60」——钱根本不会到（设计稿只在「待确认」出现该卡）
- ⚠️ 联系卡仍是 `📞 拨打` emoji + 号码 24rpx + 无 44px 头像（本批已明确 defer，非漏做）
- ⚠️ 「下单时间」直接渲染 `d.createdAt` 原始串 `2026-10-26 20:12:00`（`JacksonConfig` 全局格式），未走 `fmt.timeHuman`；同批 `my-orders` 走了 → 两页时间口径不一致，违反 §10.5「时间人话」
- ⚠️ P09 侧遗留未纳入也未声明：`.stateremain` 仍是 `--warn`（audit P1 #3 应为 `--sub`）、`.statename` 36rpx(18px) vs 19px

---

## 三、回归

| # | 项 | 结果 | 证据 |
|---|---|---|---|
| 1 | `custom-tab-bar/`、`app.json`、`app.wxss` 零改动 | ✅ | `git diff --name-only`：`app.json` **无 diff**；`custom-tab-bar/` 仅 `index.wxss`（mtime 23:43:40，早于本批首个文件 23:48:14），且 diff 内容**只改数值**（`.tabbar` 高度 100→132rpx 等），注释里明确「类名与 wxml 结构一律不动」→ 上次「图标外包一层导致 tabBar 不渲染」的结构性事故**不可能重现**；`app.wxss` diff 属第一批全局 token（mtime 23:43:59） |
| 2 | 越界改动 | ✅ 0 | `find -newermt "23:47"` 全仓库仅：`pages/pay-result/{js,wxml,wxss}`、`pages/my-orders/{js,wxml,wxss}`、`pages/order-detail/{js,wxml,wxss}` + 工程师自己的 `mobile-ui-fix-batch2.md`。即 9 个文件，无第四个页面、无 `utils/`、无 `server/` |
| 3 | `python3 tools/selfcheck.py` | ✅ `页面 24 · tabBar 5 · 错误 0`（exit 0） | 本地实测 |
| 4 | `node --check` | ✅ 3/3 | `pay-result` / `my-orders` / `order-detail` 全部 OK |
| 5 | 死绑定（wxml 引用了 js 不存在的字段） | ✅ 0 | 三页 mustache 全量提取比对，未识别标识符只有字面量（`SUCCESS/FAIL/BUY/SELL/PAY/...`）与循环内 `item.*`/`btn.*` 属性；旧的 `proofNote` 已彻底移除。反向有 3 处「setData 了但 wxml 没用」：`o.condText`、`o.remark`、`pay-result.data.entryStatus`（仅 js 内用）→ 无害，非死绑定 |
| 6 | 金额走 `fmt.money` | ✅ 三页全部 | P07 `totalText`；P08 `totalText`；P10 `totalText/feeText/settleText/refundText`。无手拼 `toFixed`、无 `¥` 与数值分离导致的格式不一致 |
| 7 | 手机号脱敏 | ✅ 展示侧合规 | 服务端已脱敏 `138****8000`，前端 `phoneMasked` 直接展示、**没有再 `maskPhone` 二次处理**（若二次处理会变成 `138 **** 8000` 与设计稿不符）——但**拨号动作拿的就是这个脱敏串**，见 P1-2 |
| 8 | 时间人话 | ⚠️ 3/4 | P08 `fmt.timeHuman` ✓、P07 倒计时 `fmt.remainHuman` ✓、P10 凭证 `deliverAt` ✓；**P10「下单时间」未格式化** |
| 9 | 单位 | ✅ | 倒计时全部带「天/小时/分/秒」单位，无裸数字 |

---

## 四、必须先修的问题（按严重度）

| # | 严重度 | 位置 | 问题 | 修法 |
|---|---|---|---|---|
| 1 | **P1** | `pages/pay-result/index.js:88` | 支付成功后 6 秒内没查到 `paid` 即置 FAIL 并**停止轮询**，同时展示「你在微信支付页取消了付款」。微信回调/查单慢 → 对**刚付完钱的用户**说「你取消了」且不再自愈。入口明明带了 `?status=SUCCESS`，却被丢弃 | `entryStatus==='SUCCESS'` 时不判负（保持处理中态继续轮询，至少 30–60s）；只有 `entryStatus==='FAIL'` 或 `tradeStatus==='CANCELED'` 才进失败态 |
| 2 | **P1** | `pages/order-detail/index.js:274` | `onCall` 把**脱敏号** `138****8000` 传给 `wx.makePhoneCall` → 真机必拨号失败（点联系卡永远打不通） | 改为调 `onViewContact()`（O07 取明文 + 留痕），或在卡上直接复用 `VIEW_CONTACT` 逻辑 |
| 3 | **P1** | `pages/order-detail/index.js:263` | 「拒绝退款（转仲裁）」调 `POST /refunds/{no}/reject` **不带 body**，后端 `RefundRequest.Reject.rejectReason` 是 `@NotBlank` → 必 400「请填写拒绝理由」，卖家退款处理半残 | 用 `wx.showModal({editable:true})` 或 `onHandleRefund` 前弹输入收 `rejectReason` 再提交 |
| 4 | **P1** | `pages/order-detail/index.wxml:20` | 收款卡只判 `role + settleText`，已取消/已退款订单也显示「买家确认后你将收到 ¥X」，金额信息误导（这批钱不会到） | 加状态门：`['WAIT_PAY','WAIT_DELIVER','WAIT_CONFIRM','REFUNDING'].includes(o.tradeStatus)`，或直接 `o.tradeStatus === 'WAIT_CONFIRM'` |
| 5 | **P1** | `pages/order-detail/index.js:115` | 详情接口失败时 `loading:false` 且 `o:null` → 除了一次 toast，**整页空白**（状态卡/商品/金额全无），用户无重试入口 | `o` 为空时渲染错误态卡片 + 「重试」按钮（`bindtap="load"`） |
| 6 | P2 | `pages/my-orders/index.wxml:14` + `app.wxss` | 筛选 chip 选中态无样式（`.chip.on` 未定义，全局只有 `.chip-on`） | 在 `my-orders/index.wxss` 加页面级 `.chip.on{background:var(--primary);color:#fff;box-shadow:none}`（不必动 `app.wxss`） |
| 7 | P2 | `pages/pay-result/index.wxml:9` | 成功态金额 `wx:if="{{order}}"`，详情失败时 P0 主角整块消失 | 加占位（`--`/骨架）并在 `loadDetail` 失败时重试一次；或失败态也展示 `pay-status.payTime` 兜底 |
| 8 | P2 | `pages/order-detail/index.js:109` | 下单时间显示 `2026-10-26 20:12:00` 原始串 | 改 `fmt.timeHuman(d.createdAt)` |
| 9 | P2 | `pages/my-orders/index.js:129` | 列表请求失败被渲染成空态「还没有买过东西 / 去逛逛」——把「加载失败」说成「没有订单」 | catch 里置 `error` 标记，渲染错误态 + 重试 |

### 已知问题（本轮不阻塞交付，登记备查）

- P07「支付方式：微信支付」「开启提醒/已开启」为静态兜底（`OrderVO.Detail` 无此二字段）；提醒条刻意不可点，避免假交互 —— 可接受，但建议要么给接口要么删块。
- P08 已完成卡的时间用 `createdAt` + 「完成」，语义偏差（无 `finishTime`）；退款中摘要为静态文案（`ListItem` 无 refund 摘要）。
- P10 凭证区标题无时间、卖家商品缩略图 160rpx（应 68px）、订单信息缺「买家付款/交付时间」，均依赖服务端补字段。
- `pages/order-confirm/index.js:100-101` 双 `?` 拼接（`...?orderNo=X?status=SUCCESS`）根源未修，本批只在 `pay-result` 入口做了兼容净化。
- `custom-tab-bar` 高度 100→132rpx 后，`order-detail` 手写的 `<view style="height:180rpx">` 占位与实际 `actionbar` 高度仍有约 30px 富余（G24，第一批遗留）。

---

# 第二轮复核（8 条回修 + 两条反驳裁决）

> 方式：只读复核，不采信双方自述，全部回读 `server/` 与 `miniprogram/` 源码。
> 结论：**8 / 8 通过（3 条带非阻塞备注），两条反驳工程师均正确，可交付。**

## 一、两条反驳的裁决

### 反驳 A：`paid` 的语义 —— **工程师正确**

后端原文（`PayService.java:159-172`）：

```java
public PayVO.PayStatusResult payStatus(Long uid, String orderNo) {
    ...
    if (order.getPayStatus() != null && order.getPayStatus() == TradeEnums.PayStatus.PAID.code()) {
        return new PayVO.PayStatusResult(true,
                TradeEnums.Status.of(order.getTradeStatus()).name(), order.getPayTime());
    }
    TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
    if (status.isTerminal() || status == TradeEnums.Status.REFUNDING) {
        return new PayVO.PayStatusResult(false, status.name(), order.getPayTime());
    }
    ...
    return new PayVO.PayStatusResult(false, status.name(), null);   // :205 未支付兜底
}
```

- `paid` 取自 `ct_order.pay_status == PayStatus.PAID`，是**订单级「是否已支付」**，不是「本次支付动作是否成功」。
- 未支付订单**每一轮都返回 `paid=false`**（:205），且支付成功前回调/查单未到时同样 `paid=false`（:174-196 查单未命中即落到 :205）。
- 因此 **`paid===false` 不能作为失败信号**——它无法区分「用户取消了」和「回调还没到」。工程师的反驳成立；若按 `paid===false` 进失败态，**第一轮就会误判**。
- 唯一可靠的失败信号只有 `tradeStatus`：`CANCELED`（:202 超时关单后主动返回，或 :170 终态返回）。这也正是第一轮我提的「6 秒计数超时不能当失败信号」的同一逻辑——两种判法都错，只有 `CANCELED` 对。

⚠️ 补充一个**双方都没提的漏项**：`REFUNDED` / `REFUNDING` 在 :170 也是 `paid=false` + 非 CANCELED。若用户拿到一个「已支付后又退款」的订单号进到本页，改后逻辑会**永久停在「确认中」**。实际路由上 `pay-result` 只由 `order-confirm` 下单后跳入，走不到该场景，**记录备查，不阻断**。若要收口，把失败集合改为 `['CANCELED','REFUNDED','REFUNDING'].includes(d.tradeStatus)`。

### 反驳 B：枚举名 —— **工程师正确**

`TradeEnums.Status`（:30-37）全量 7 个值：

```java
WAIT_PAY(0, "待支付"), WAIT_DELIVER(1, "待交付"), WAIT_CONFIRM(2, "待确认收货"),
FINISHED(3, "已完成"), CANCELED(4, "已取消"), REFUNDING(5, "退款中"), REFUNDED(6, "已退款");
```

**不存在 `CONFIRMED_PENDING` / `COMPLETED`**。收款卡状态门用的 `WAIT_CONFIRM` / `FINISHED` 均为真实枚举名，`d.tradeStatus` 由 `status.name()` 序列化（`OrderService.java:409`），字符串比较成立。

覆盖度：「钱确实会到卖家手上」= 买家确认收货之后（`OrderService.confirm` 同步建结算单）即 `FINISHED`；`WAIT_CONFIRM` 是设计稿 p10 的预期态。`WAIT_DELIVER` 尚未进入确认环节、`CANCELED/REFUNDING/REFUNDED` 这笔钱不会到账 → **排除正确，无遗漏**。`amounts.settleAmount` 仅卖家非 null 且 DB `NOT NULL`，`FINISHED` 态同样有值。

## 二、8 条逐项状态

| # | 项 | 判定 | 证据 |
|---|---|---|---|
| 1 | P07 判定逻辑 / 降频 / 不停 / 重计时 / CLOSED 隐藏重付 | ✅（1 处 P2 备注） | 只剩 3 个信号（`index.js:107-126`）：`paid===true`→SUCCESS、`tradeStatus==='CANCELED'`→FAIL/CLOSED、入口 `FAIL`→FAIL/CANCELED；**入口 `SUCCESS` 走 else 一直 `PAYING`，代码里已无任何「计数到了就翻失败」的路径**（旧 `MAX_POLLS` 已删）。降频按 `_pollStart` 计算 `elapsed`：`<30s`→3s、`30–60s`→10s、`≥60s`→30s 且置 `confirming`（`scheduleNext` :94-105），**无任何清定时器分支**（只在 SUCCESS / CANCELED 停）。`onShow→startPoll()` 重设 `_pollStart`（:90）✓ 重新计时。CLOSED 时 `wx:if="{{failReason === 'CANCELED'}}"`（wxml:97）→ **「重新支付」确实隐藏，只剩「查看订单」** ✓，副文案也随 `failReason` 切成「订单已关闭，超时未支付」✓ |
| 2 | 联系卡整卡走 O07 | ✅ | `onCall` **已彻底删除**（全站 grep 无 `onCall`）；`makePhoneCall` 仅剩 `index.js:219`，实参是 O07 返回的**完整明文** `d.phone` ✓；wxml:73 `bindtap="onViewContact"` 整卡走取号+留痕 ✓；无任何残留把 `phoneMasked` 传下去 |
| 3 | 拒绝退款带理由 | ✅（1 处 UX 备注） | `wx.showModal({editable:true, placeholderText})`（:296-305）；`!reason` 直接 `return` **不发请求** ✓；超 300 字前端先拦（对齐 `@Size(300)`）✓；body 字段 `{ rejectReason: reason }`（:316）与 `RefundRequest.Reject.rejectReason` 逐字一致 ✓；`libVersion: 3.7.8` 支持 `editable`（需 2.17.1+）✓。备注：用户点「取消」与「理由为空」都回落 `''`，共用同一条 toast，取消也会被提示「请填写拒绝理由」（小体验瑕疵） |
| 4 | 收款卡状态门 + FINISHED 文案 | ✅ | `moneyStatus = status === 'WAIT_CONFIRM' \|\| status === 'FINISHED'`、`showMoney = role==='SELLER' && hasSettle && moneyStatus`（:86-87），wxml 只读 `o.showMoney` ✓。**已取消/已退款确实不再显示**；`moneyLabel` / `moneyNote` 按 FINISHED 切成「本次交易已结算 / 到账情况可在「我的收入」查看」✓ |
| 5 | 详情失败错误态 + 重试 | ✅（1 处 P2 备注） | wxml:8-12 错误态 = `icon-refresh`（图标存在）+ 文案 + `.btn.btn-sm` 重试；`.err-wrap/.err-text` 走全局（app.wxss:414/418）、`.err-icon` 页面级定义（wxss:56）✓；`retry()` 先清 `error` 再 `load()` ✓；`load()` 里 `loading: !this.data.o` → **有内容不闪骨架** ✓。备注：`catch` 里 `error: true` 不带 `!o` 守卫，而 wxml 中 `error` 分支排在 `o` 之前 → 已有内容时刷新失败会把内容整页换成错误态（有重试，不算数据丢失） |
| 6 | 筛选 chip 选中态 | ✅ | `my-orders/index.wxss:41-46` 新增页面级 `.chip.on{background:var(--primary);color:#fff;box-shadow:none;font-weight:500}`，特异性 (0,2,0) 压过全局 `.chip` (0,1,0) ✓；未动 `app.wxss` ✓ |
| 7 | 下单时间人话 | ✅ | `createdAtText: fmt.timeHuman(d.createdAt)`（:118）+ wxml:86 改用 `{{o.createdAtText}}`，与 my-orders 同口径 ✓ |
| 8 | error 态 vs 空态 | ✅ | `refresh()`：`loading: !list.length`、`catch` 里 `error: !this.data.list.length`（:134）→ **首屏失败走错误页、有内容时保持原列表** ✓；wxml:27 错误分支在空态之前，空态只在 `list.length===0 && !error` 时出现 ✓；翻页失败 `.catch` 空实现保持现状、可再次上拉 ✓ |

死绑定复查：三页 wxml 全量 mustache 比对，**0 死绑定**（新增的 `confirming` / `failReason` / `showMoney` / `moneyLabel` / `moneyNote` / `createdAtText` / `error` 全部双向接通）。

## 三、轮询风险评估（工程师改法带来的新风险）

**结论：不卡死、有出口，但存在一处「页面销毁后仍在轮询」的泄漏，记 P2 必修。**

| 风险点 | 判定 | 依据 |
|---|---|---|
| 用户没付款、留在页面 → 永久「确认中」？ | ✅ 不卡死，**有服务端兜底** | 订单到 `pay_expire_time` 后，下一次 `pay-status` 会主动关单并返回 `CANCELED`（`PayService.java:199-203`），前端随即转 FAIL/CLOSED 并停轮询；即便退款等异常态，`REFUNDED` 也会走同一出口分支（见反驳 A 备注） |
| 60s 后是否给了人工出口？ | ✅ 有 | `confirming` 时标题切「支付结果确认中」、副文案「请稍后在「我的订单」查看结果，无需重复支付」，且**仍保留「查看订单」按钮**（wxml:114-120）→ 用户任何时候都能自己走出去 |
| `onHide`/`onUnload` 是否清定时器？ | ✅ 清了 | `clearTimers()` 同时 `clearTimeout(_pollTimer)` + `clearInterval(_remainTimer)`，两个生命周期都挂 ✓ |
| 会不会页面销毁后还请求？ | ⚠️ **会（有界）** | `clearTimers()` 只清「当前挂着的那个 timer」。若 `onHide`/`onUnload` 时**恰有一个 `pay-status` 请求在途**，它的 `.then` 仍会执行 `scheduleNext()`（:121/124）→ **重新挂上新 timer**，于是隐藏/销毁后继续按 3s→10s→30s 轮询。链条最终会被订单关闭(`CANCELED`)或支付成功自然终止，**有界（≈支付时限）**，且会对已销毁页面 `setData`（控制台告警），不是崩溃 |
| 修法 | 一行 | `scheduleNext()` 开头加 `if (this._inactive) return`，在 `onHide`/`onUnload` 里置 `this._inactive = true`、`onShow` 里复位；或在 `.then` 里判断 `if (!this._pollStart) return` |
| 其他小项 | ⚠️ | `confirming` 不在 `startPoll` 里复位：从 >60s 的确认中离开再回来，前 30s 仍显示「确认中」文案（语义不算错，属口径不严） |

按验收标准：**「不泄漏 + 有出口」→ 泄漏一项未完全满足，但因有界且不卡死用户，评为 P2 而非 P1**，不阻断本次交付。

## 四、回归（第二轮）

| 项 | 结果 | 证据 |
|---|---|---|
| `custom-tab-bar/`、`app.json`、`app.wxss` 仍零改动 | ✅ | `app.json` 无 diff；`app.wxss`(mtime 23:43:59) 与 `custom-tab-bar/index.wxss`(23:43:40) 时间戳**早于本批首文件**，第二轮未再触碰；`find -newermt 23:47` 结果里不含这两个文件 |
| 越界 | ✅ 0 | 23:47 之后全仓库被改文件 = 3 个目标目录的 9 个文件 + 2 份文档（`mobile-ui-fix-batch2.md`、本复核文档），无第四个页面、无 `utils/`、无 `server/` |
| `python3 tools/selfcheck.py` | ✅ `页面 24 · tabBar 5 · 错误 0`（exit 0） | 本地实测 |
| `node --check` ×3 | ✅ 3/3 | 三个 js 全部通过 |

## 五、放行判断

**8 条回修全部落地，两条反驳工程师均正确，我第一轮的 5 个 P1 已全部消除（P07 误判 → 改为只在 CANCELED/入口 FAIL 判负；P10 拨号 → 走 O07；拒绝退款 → 带 `rejectReason`；收款卡 → 状态门收紧且 FINISHED 换文案；详情失败 → 可重试错误态）。三页可以交付给用户看。**

遗留（均不阻塞交付，建议下一批顺手带走）：

1. **P2** `pay-result/index.js`：`scheduleNext` 缺 `_inactive` 守卫 → 在途请求回包会在页面隐藏/销毁后重新起轮询（有界，最长≈支付时限）。
2. **P2** `order-detail/index.js:132`：`error: true` 建议改 `error: !this.data.o`，避免有内容时刷新失败把内容整页换成错误态。
3. **P2** `pay-result` 失败集合建议补 `REFUNDED` / `REFUNDING`（当前这两个状态会永久停在「确认中」，正常路由走不到）。
4. **P3** 拒绝退款弹窗：用户点「取消」也会被提示「请填写拒绝理由」，建议区分取消与空值。
5. **P3** `confirming` 未在 `onShow` 复位。
6. 第一轮登记的「已知问题」（静态兜底文案、`finishTime` 缺失、`📞` emoji、`order-confirm` 双 `?` 根源、G24 占位富余）保留不变。
