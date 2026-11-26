# UI 修复第一批（S1）· 全局样式层对齐设计稿

> 范围：样式层全部落在 `.wxss`。**破例改动（已获 lead 批准）**：`custom-tab-bar/index.wxml`（仅红点渲染那一处结构）+ `custom-tab-bar/index.js`（补未读数读取）。其余任何 `.wxml` / `.js` / `.json` 均未改动，未改 inline style。
> 基线：`design/assets/app.css`（v2.0 活力珊瑚，画布 375px）；换算 **设计稿 1px = 2rpx**。
> 校验：`python3 tools/selfcheck.py` → `页面 24 · tabBar 5 · 错误 0`；`node --check custom-tab-bar/index.js` 通过。

## 改动清单（14 个文件 / 63 处，含第 2 轮回修 7 处）

| 文件 | 处数 | 涉及章节 |
|---|---|---|
| `miniprogram/app.wxss` | 30 | A B C D E F G H I J K L M |
| `miniprogram/custom-tab-bar/index.wxss` | 6 | B M + 红点 |
| `miniprogram/custom-tab-bar/index.wxml` | 1 | M 红点（破例批准） |
| `miniprogram/custom-tab-bar/index.js` | 2 | M 红点数据源（破例批准） |
| `miniprogram/pages/home/index.wxss` | 5 | B E N |
| `miniprogram/pages/category/index.wxss` | 3 | B N |
| `miniprogram/pages/profile/index.wxss` | 2 | B H |
| `miniprogram/pages/login/index.wxss` | 1 | B |
| `miniprogram/pages/product-detail/index.wxss` | 1 | B |
| `miniprogram/pages/wanted/index.wxss` | 1 | C |
| `miniprogram/pages/wanted-detail/index.wxss` | 1 | C |
| `miniprogram/pages/my-income/index.wxss` | 1 | C |
| `miniprogram/pages/search/index.wxss` | 1 | E |
| `miniprogram/pages/school-select/index.wxss` | 1 | E |

---

## A. 全局 `box-sizing`（G23，影响 22 页）— 已改

`app.wxss`（新增，紧跟 `page{}` 之后）：

```css
view, scroll-view, swiper, button, input, textarea, picker { box-sizing: border-box; }
```

- 未用 `*`：小程序里 `*` 会波及自定义组件 shadow 节点与原生组件，行为不可控，故显式列出会带 padding 的容器标签。
- **P03 分类页 20px 溢出已修好**：`.page.cat-page{height:100vh}` + `.page{padding-bottom:40rpx}` 在 content-box 下总高 = 100vh + 20px；改 border-box 后总高正好 100vh。
- 横向复核过全部「显式宽/高 + padding」的元素：本仓所有该组合都是**只有横向 padding**（`.btn/.btn-sm/.chip/.tag/.cell/.searchpill/.search-input/.badge` 等），因此只会「变窄/变矮」而不会挤爆内容，逻辑上无不安全项。
- 行为变化（预期内、需目视确认）：`.empty .btn{width:360rpx}`、`.err-wrap .btn{width:300rpx}` 这类「定宽 + 左右 padding」的按钮总宽从 440/380rpx 收敛到 360/300rpx。

## B. 字重回调（G1，影响 22 页）— 已改

`app.wxss`

| 选择器 | 旧 | 新 |
|---|---|---|
| `.h1` | 600 | **500** |
| `.h2` | 600 | **500** |
| `.h3` | 600 | **500** |
| `.sect-title` | 600 | **500** |
| `.sheet-title` | 600 | **500** |
| `.price` | 600 | **500**（见 C） |

**保留 600**：`.strong`、`.badge`（语义强调类，契约保留）。

`custom-tab-bar/index.wxss`：`.ti.on .ti-text` 600 → **400**（设计稿 `.ti.on` 只改 color；与基态一致，规则保留是为了显式声明口径，不放任"以后有人再加粗"）。

页面 wxss 7 处 600 逐项判定（全部改 500，理由如下）：

| 文件:行 | 选择器 | 判定 | 理由 |
|---|---|---|---|
| `category:37` | `.cat-item.on` | → 500 | 选中态强调；设计系统强调字重是 500（对照 `.seg span.on{font-weight:500}`），属于"字重偏粗"而不是"数字强调" |
| `category:90` | `.sort-item.on` | → 500 | 同上，排序选中态 |
| `home:21` | `.school-name` | → 500 | 设计稿 `.school-btn{font-size:17px;font-weight:500}` 直接命中 |
| `home:87` | `.wantedbar-title` | → 500 | 设计稿 `.wantedbar b{font-size:13px;font-weight:500}` 直接命中 |
| `login:36` | `.brand-title` | → 500 | 等价 `.h1`（22px），设计稿 h1 = 500 |
| `product-detail:163` | `.seller-name` | → 500 | 等价 `.h3`（15px），设计稿 h3 = 500 |
| `profile:15` | `.login-cta` | → 500 | 「点击登录」是标题位文案（`.cell-title` 内），不是数字/金额，走 500 强调 |

> 全站已无 600 残留：`grep -rn "font-weight: *600" miniprogram/pages/` → 0 命中。

## C. `.price` 去主色（G2，8 页）— 已改

`app.wxss .price`：`color: var(--primary-deep)` → **`var(--ink)`**；`font-weight: 600` → **`500``；字号 34rpx / letter-spacing -.6rpx 不变（不改字距，避免动到 8 页的行宽）。

**例外保留（逐处确认过设计稿，未改）**

| 位置 | 选择器 | 处理 | 依据 |
|---|---|---|---|
| `pages/publish/index.wxss:29` | `.kv.total .v` | **保留 `--primary-deep`** | 「你到手」= 发布页唯一焦点金额；设计稿 p13 结算条 |
| `pages/my-income/index.wxss:4` | `.sum-num` | **改为 `--primary-deep`** | 设计稿 p17 `.top .big{color:var(--primary-deep)}`。全局 `.price` 改 ink 后焦点位会丢失，必须显式覆写；这也是审查报告 G27「收入大字应为 `--primary-deep`」的落点 |
| `pages/order-detail` | `.oprice`、`.kv.total` | **保持 ink（无 color 声明 = 继承）** | 设计稿 p09 买家侧「实付金额」用 `.price` 且**无颜色覆写** → ink 才正确；卖家侧「应结算金额」才用 primary-deep，属 G27 未分配范围（见遗留项） |

#### `my-income` 两个数字的颜色：核对 `design/p17-my-income.html` 的实际取值

设计稿 p17 里一共三处数字，color 分别是：

| 设计稿选择器 | 内容 | 字号 | color（原文） |
|---|---|---|---|
| `.top .big` | ¥411.60（待结算 · 主数字） | 28px | **`var(--primary-deep)`** |
| `.top .split b` | ¥86.24 / ¥45.80（待确认收款 / 已到账 · 副数字） | 15px | **`var(--primary-deep)`** |
| `.item .amt` | 每笔明细金额 | 16px | 无 color → 继承 `--ink` |

我们的落点：

| 我们的类 | 内容 | 处理 | 与设计稿 |
|---|---|---|---|
| `.sum-num`（累计到手，60rpx） | 页面唯一焦点金额 | **`--primary-deep`** | ✅ 对齐 `.top .big` |
| `.sum-item .v`（待到账 / 累计服务费，28rpx） | 副数字 | **留 `--ink`（不改）** | ⚠️ 设计稿 `.split b` 用的是 `--primary-deep`，此处**主动偏差** |
| `.bmoney`（明细「到手 ¥x」） | 明细金额 | 已是 `--ink` | ✅ 对齐 `.item .amt` |

**副数字留 `--ink` 的理由**（按 lead 指示执行，特此登记）：

1. 避免同一张汇总卡上出现两处主色金额，主次只能靠字号区分；
2. 符合 G29「非焦点位回 `--ink`」的口径；
3. 与设计稿 `.item .amt`（明细金额用 ink）的口径一致，不会出现"整页除了表头全是主色"。

> 若要严格照搬 p17，只需把 `.sum-item .v` 改成 `color: var(--primary-deep)` 一处；本批按"聚焦唯一焦点金额"的原则留 ink。

**金额自建类（G29）**

| 文件 | 选择器 | 旧 | 新 |
|---|---|---|---|
| `wanted/index.wxss` | `.wbudget` | `--primary-deep` | **`--ink`**（设计稿 p20 `.budget{color:var(--ink)}` 精确命中） |
| `wanted-detail/index.wxss` | `.wbudget` | `--primary-deep` | **`--ink`**（设计稿 p22 `.budget` 无 color → ink） |
| `my-income` `.bmoney` | — | 已 `--ink` | 不动 |
| `.fprice` / `.oprice` / `.gprice` / `.lprice` / `.cprice` | — | 无 color（继承 ink）+ 500 + tabular-nums | **不动**：已与 `.price` 口径一致（500 / tabular / ink）。改成引用 `.price` 必须动 wxml 类名，属后续批次 |
| `refund-apply .oprice` | — | `--danger` | **保留**：退款金额是语义色（退款场景的扣款方向），不是"用主色装饰金额" |

## D. 按钮（G3/G4）— 已改

`app.wxss`

| 选择器 | 旧 | 新（= 设计稿） |
|---|---|---|
| `.btn` | `height:88rpx` | **96rpx**（48px） |
| `.btn-sm` | `68rpx` / `radius 16rpx` | **76rpx** / **20rpx**（38px / 10px） |
| `.btn-lg` | `96rpx` | **104rpx**（52px，与 `.btn` 撞车的冲突解除） |
| `.btn.sm`（兼容层） | 76rpx / font 28rpx / 无圆角 | 76rpx / **font 26rpx** / **radius 20rpx** / **padding 0 28rpx** |

`.btn.sm` 与 `.btn-sm` 现在**完全同规格**（前者 `0,2,0` 优先级更高，所以必须逐项写全，否则旧页面会出现 14px 字 / 0 圆角的小按钮）。

## E. 搜索框形状（G5，3 页）— 已改

| 文件 | 选择器 | 旧 | 新 |
|---|---|---|---|
| `app.wxss` | `.searchpill` | `84rpx` / `radius 999rpx` / `font 27rpx` | **88rpx** / **28rpx** / **28rpx** |
| `home` | `.search-icon` | `34rpx` | **36rpx**（18px） |
| `home` | `.search-ph` | `font 27rpx` | **28rpx** ← 页面级覆写，不同步改则 `.searchpill` 的 14px 被子类压回 13.5px |
| `search` | `.search-input` | `radius 999rpx` / `padding 20rpx 30rpx` / `font 30rpx` | **`radius 28rpx` / `height 88rpx` / `padding 0 28rpx` / `font 32rpx`** |
| `school-select` | `.search-input` | `radius 24rpx` / `padding 22rpx 28rpx` | **`radius 28rpx` / `height 88rpx` / `padding 0 28rpx`**（font 32rpx 原本就合规） |

> `search` / `school-select` 是**真实 `<input>`**，字号按 J 的硬规则取 16px（32rpx）而不是设计稿的 14px——两者冲突时 iOS 自动缩放是更严重的体验缺陷。这条偏差在下面「遗留项」里也记了一笔，供设计二次确认。

## F. 标签形状（G6，18 页）— 已改

`app.wxss .tag`

| 属性 | 旧 | 新 |
|---|---|---|
| `height` | 36rpx | **40rpx**（20px） |
| `border-radius` | 8rpx | **999rpx**（胶囊） |
| `padding` | 0 12rpx | **0 14rpx**（7px） |
| `font-weight` | 500 | **400** |
| `font-size` | 20rpx | 不变（10px） |

`.tag-gray / .tag-danger / .tag-success / .tag-warn / .tag-info` 及兼容层的 `.tag-ok / .tag-mute / .tag-primary` **只覆盖颜色，未动形状**，无重复声明冲突。

## G. 筛选胶囊（G7，12 页）— 已改

`app.wxss .chip`：`height 60rpx → 70rpx`（35px）；`padding 0 26rpx → 0 28rpx`（14px）。

## H. 头像（G9，5 页）— 已改

`app.wxss .avatar`

| 属性 | 旧 | 新 |
|---|---|---|
| 尺寸 | 96rpx | **88rpx**（44px） |
| font-size | 36rpx | **30rpx**（15px） |
| 底色 | `var(--soft)` 纯色 | **`linear-gradient(145deg,#FFE9E0,#FFCDBA)`** |
| 文字色 | `var(--primary-deep)` | **`#A8441F`** |

`.avatar-sm` 64rpx / 26rpx **不动**（32px）。

**页面覆写必须同步**：`pages/profile/index.wxss .avatar` 原来写死 `100rpx / var(--soft) / --primary-deep / 40rpx`，已整段对齐到 88rpx / 渐变 / #A8441F / 30rpx，并补 `flex:none`（设计稿 `.avatar{flex:none}`，防止 flex 行内被压扁）。**这是本批最容易"改了等于没改"的一处**。

## I. 列表行（G14，6 页）— 已改

`app.wxss`：`.cell` `min-height 108rpx → 104rpx`、`padding 0 32rpx → 0 28rpx`；**`.cell::after` 的 `left:32rpx → 28rpx`**（不改则分隔线起点比文字内缩多 2px）。

> 设计稿是 `padding:12px 14px`（有上下 padding）。本仓 `.cell` 用「min-height + 垂直居中」实现，视觉等价且不牵动 6 页内容高度，故**保留 0 垂直 padding**，只对齐 min-height 与左右 padding。

## J. 表单（G15，8 页）— 已改

| 选择器 | 旧 | 新 |
|---|---|---|
| `.field` | `padding: 24rpx 0` | **28rpx 0**（14px） |
| `.flabel` | `font 24rpx` / `weight 500` | **26rpx**（13px）/ **400** |
| `.input, .textarea` | `font 30rpx` | **32rpx**（16px，防 iOS 聚焦缩放硬规则） |
| `.textarea` | `font 30rpx` | **32rpx** |
| `::placeholder` | `28rpx` | **30rpx**（15px） |

`pages/search`、`pages/school-select` 的 `.search-input` 同为真实 `<input>`，一并按 16px 处理（见 E）。

## K. 金额明细（G16，5 页）— 已改

`app.wxss .kv`：`padding 8rpx 0 → 14rpx 0`（7px）。
`pages/product-detail/index.wxss .kv` 已是 14rpx 0，页面覆写与全局值**现在一致**，无需再改。

## L. 空态规格（G10，12 页）— 已改

| 选择器 | 旧 | 新 |
|---|---|---|
| `.empty` | `padding:140rpx 60rpx` | **112rpx 40rpx**（56/20px） |
| `.empty-icon` | 无尺寸、`--line-strong` | **96rpx × 96rpx**（48px）、`--hint`、`opacity .6` |
| `.empty-title` | `--sub` | **`--ink`**，`font-weight:400` |
| `.empty-btn` | `margin-top:36rpx` | **76rpx / font 26rpx / radius 20rpx / padding 0 28rpx / margin-top 32rpx**（与 `.btn-sm` 同规格） |

- `.empty-icon` 与 `.mk-icon` 同节点使用（`class="mk-icon icon-empty-box empty-icon"`）：`app.wxss` 晚于 `@import "styles/icons.wxss"` 生效，同优先级（0,1,0）后者胜出，96rpx 能覆盖 `.mk-icon` 的 42rpx。
- `.empty .icon{font-size:104rpx}`（兼容层，emoji 用）**未动**——emoji 替换属 G11，留给后续批次。
- 各页 wxml 里的 emoji 一个没碰（按指示）。

## M. tabBar 四处修正 + 联动（G21/G22 + 红点）— 已改（含 1 处必要偏差）

`custom-tab-bar/index.wxss`

| 选择器 | 旧 | 新 |
|---|---|---|
| `.tabbar` | `height 100rpx` / `padding-top 8rpx` / 无下留白 | **132rpx** / **16rpx** / **padding-bottom 12rpx** |
| `.safe-bottom` | `height calc(100rpx + safe)`、`padding-bottom safe` | **`calc(132rpx + safe)`**、**`calc(12rpx + safe)`** |
| `.ti` | `color: var(--hint,#A8968D)` | **`var(--sub,#7A655C)`** |
| `.ti.on .ti-text` | 600 | **400** |
| `.pub` | `background: var(--primary-bright,#FF7A52)` / `margin-top:-36rpx` | **`var(--primary,#FF5A2E)`** / **-32rpx**（-16px） |
| `.ti-icon-wrap.dot::after` | 不存在（红点从未画出） | **新增**：12rpx 圆点 + `box-shadow:0 0 0 3rpx var(--card)`，挂在**非 mask 容器**上 |

联动同步（不同步就会出现「底部被遮 16px / 留 16px 空档」）：

| 文件 | 选择器 | 旧 | 新 |
|---|---|---|---|
| `app.wxss` | `.safe-tabbar` | `100rpx + safe` | **132rpx + safe** |
| `app.wxss` | `.has-tabbar` | `120rpx + safe` | **132rpx + safe** |
| `app.wxss` | `.actionbar.above-tabbar` | `bottom:100rpx + safe` | **132rpx + safe** |

### ⚠️ 只改 `.tabbar` 的 height 等于没改：`.safe-bottom` 才是生效点

模板根节点是 `<view class="tabbar safe-bottom">`，`.safe-bottom` 在文件里排在 `.tabbar` **之后**、同为单类选择器（0,1,0）→ 它的 `height` 覆盖 `.tabbar` 的 `height`。所以：

1. `132rpx` 必须写进 **`.safe-bottom`**（否则高度仍是 `100rpx + safe`，`.ti` 88rpx + 上下 padding 会直接溢出）；
2. `.safe-bottom` 的 `padding-bottom` 不能保留裸 `env()`（`env()` 在无刘海机型上为 0），改成 `calc(12rpx + env())`，否则 `.tabbar` 里新加的 12rpx 下留白会被完全吃掉；
3. `height: calc(132rpx + env())` 与 `padding-bottom: calc(12rpx + env())` 在 border-box 下互补：内容盒 = `132 + safe − 8 − (12 + safe)` = **112rpx**，安全区不会被重复计算。

### ✅ `padding-top` 8rpx → 16rpx：算式证明（复核后保留）

设计稿原文（`design/assets/app.css` L46、L84、L85、L88）：

```css
*{box-sizing:border-box;}                                   /* L46 */
.tabbar{height:66px;display:flex;align-items:center;         /* L84 */
        border-top:1px solid var(--line);padding-bottom:6px;}
.tabbar .ti{height:44px;display:flex;flex-direction:column;  /* L85 */
            align-items:center;justify-content:center;}
.tabbar .pub{width:46px;height:46px;margin-top:-16px;}       /* L88 */
```

**设计稿的 `.ti` 落点**（border-box，66px 已含 1px border + 6px padding）

| 步 | 算式 | 结果 |
|---|---|---|
| ① 内容盒高 | 66 − 1(border-top) − 6(padding-bottom) | 59px |
| ② `.ti` 距内容盒顶 | `align-items:center` → (59 − 44) / 2 | 7.5px |
| ③ `.ti` 距外框顶 | 1 + 7.5 | **8.5px** |
| ④ `.ti` 距外框底 | 66 − (8.5 + 44) | **13.5px** |

**我们的实现**（height 132rpx = 66px、`padding-top:16rpx` = 8px、`padding-bottom:12rpx` = 6px、`border-top:1rpx` = 0.5px、`align-items:flex-start`）

| 步 | 算式 | 结果 | 对照设计稿 |
|---|---|---|---|
| ① 内容盒高 | 66 − 0.5 − 8 − 6 | 51.5px（≥ item 44px，不溢出） | — |
| ② `.ti` 距外框顶 | 0.5 + 8 | **8.5px** | ✅ 完全一致 |
| ③ `.ti` 距外框底 | 66 − (8.5 + 44) | **13.5px** | ✅ 完全一致 |

**反证**：若保持 `padding-top:8rpx`（4px），`.ti` 距顶 = 4.5px（比设计稿高 **4px**）、距底 = 17.5px（多 **4px**）。
→ **16rpx 成立，保留**；一行回退方案作废。

> 根因：设计稿用 `align-items:center` 让 44px 的 item 在 59px 内容区里居中（顶 7.5px）。本组件因为要让中间发布按钮凸出，只能用 `align-items:flex-start`，居中那 8px 必须显式用 `padding-top` 补出来，否则 item 会整体上浮 4px。

**实测复核**（headless Chrome 按真实 px 值渲染组件复刻，`getBoundingClientRect()` 读数，非推断）：

| 变量 | `.ti` 距顶 | `.ti` 距底 | `.pub` 距顶 |
|---|---|---|---|
| A：`padding-top:4px`（= 旧 8rpx） | 5px | 17px | −4px |
| B：`padding-top:8px`（= 新 16rpx） | 9px | 13px | 0px |
| 设计稿目标 | 8.5px | 13.5px | −0.5px |

复刻里 `border-top` 取 1px（设计稿值），而小程序实际是 `1rpx` = **0.5px**，因此 B 的三个读数各减去 0.5px → **8.5 / 13.5 / −0.5px，与设计稿完全一致**；A 则整体偏 3.5–4px。实测与算式吻合，`padding-top:16rpx` 确认保留。

### 顺带更正上一版的一处错话：`.pub` 的凸出量

上版我写"`-32rpx` 让按钮凸出 8px"是**错的**（当时误把 border box 当 margin box 做居中计算）。正确算式（`align-items/justify-content: center` 居中的是**外边距盒**）：

- **设计稿**：`.pub` 是 `.tabbar` 的直接子元素。外边距盒高 = 46 + (−16) = 30px → 距内容盒顶 (59 − 30)/2 = 14.5px → border-box 顶 = 14.5 − 16 = −1.5px → 距外框顶 = 1 − 1.5 = **−0.5px**。
- **我们的实现**：`.pub` 嵌在 `.ti`（44px、`justify-content:center`）里。外边距盒高 = 30px → 距 `.ti` 顶 (44 − 30)/2 = 7px → border-box 顶 = 7 − 16 = −9px → 距外框顶 = 8.5 − 9 = **−0.5px**。

两者**完全相同**：设计稿的发布按钮本来就只比 tabBar 顶边高出 0.5px（视觉上是"贴着顶边"而不是"高高凸起"）。所以 `margin-top:-32rpx` **不需要改**，与 `padding-top:16rpx` 组合后像素级对齐设计稿。

### ✅ 红点：已修复并**渲染验证通过**（破例改 1 处 wxml）

`custom-tab-bar/index.wxml`（**本批唯一改动的 wxml**，仅红点渲染那一处）

```html
<view class="ti-icon-wrap {{item.icon === 'bell' && unread > 0 ? 'dot' : ''}}">
  <view class="mk-icon icon-{{item.icon}} ti-icon"></view>
</view>
```

`custom-tab-bar/index.wxss`：删掉 `.ti-icon.dot::after`，改为 `.ti-icon-wrap{position:relative;display:flex;flex:none}` + `.ti-icon-wrap.dot::after`（12rpx 圆点、`right/top:-2rpx`、`box-shadow:0 0 0 3rpx var(--card)`）。

`custom-tab-bar/index.js`：新增 `lifetimes.attached() → syncUnread()`，自己拉 `/messages/unread-count`。**这是必须的**——普查确认 `unread` 此前只有首页 `refresh()` 里 `getTabBar().setData({ unread })` 一处赋值，其余 4 个 tab 页的 tabBar 实例 `unread` 恒为 0，红点永远不显示。

**验证方式（实际渲染，不是推断）**：用 headless Chrome 把「旧写法（dot 挂在 mask 元素上）」与「新写法（dot 挂在包裹层上）」并排渲染成图（真实 `.icon-bell` data-URI mask + 真实色值，4× 缩放）：

- 旧写法：**铃铛右上角什么都没有**（mask 把 `::after` 裁掉了）→ 实测证实了此前的判断；
- 新写法：**红点正常渲染**，2rpx 白环把红点和铃铛分开。

`python3 tools/selfcheck.py` → `页面 24 · tabBar 5 · 错误 0`（已校验 wxml 闭合）；`node --check custom-tab-bar/index.js` 通过。

## N. 去卡片投影（G12，违反契约 §4）— 已改

| 文件 | 选择器 | 处理 |
|---|---|---|
| `home` | `.pcard` | **删除** `box-shadow: var(--shadow-card)` |
| `category` | `.item` | **删除** `box-shadow: var(--shadow-card)` |

- `--shadow-card` 变量本身**保留**在 `app.wxss :root`（现在全站 0 处引用，留给后续）。
- 其余卡片类（`.ocard/.mcard/.bcard/.wcard/.lcard/.fcard/.gcard/.item(in app)/.pcard(app 兼容层)`）经普查本来就没有阴影，无需改动。

**明确保留的阴影（契约允许 / 非卡片）**

| 位置 | 保留理由 |
|---|---|
| `.pub`（`custom-tab-bar`） | 契约明确允许的发布按钮浮起 |
| `.sheet`（`.sheet .grab` 无阴影；`.sort-pop` 用 `--shadow-float`） | 浮层，`--shadow-float` 是浮层专用 |
| `.actionbar.above-tabbar` | 契约明确允许 |
| `.card-line` / `.btn-ghost` / `.btn.ghost` / `.chip` / `.img-add` | 这些是 `inset` 描边（视觉上是 1px 线），不是投影；删了会丢按钮/胶囊轮廓 |
| `home .iconbtn.dot::after`、`tabbar .ti-icon-wrap.dot::after` | 红点与底色之间的 3rpx 白环，靠 box-shadow 实现，不是卡片投影 |
| `login .logo`、`product-detail .gallery-back` | 品牌徽标 / 覆盖在照片上的悬浮按钮，需要浮起感；契约 §4 约束的是"卡片"，不是这两个 |

---

## 保留不改 / 未分配项（登记，供下一批）

| 项 | 说明 |
|---|---|
| G8 `.seg` 底色与选中态 | 属 P0，但不在本批 A–N 清单内，未动 |
| G11 / G30 emoji 与字符图标（40 处） | 要改 wxml，后续批次 |
| G13 `.thumb.v1–v4` 渐变占位体系 | 要改 wxml 类名 |
| G17 `.sect` 语义 / G18 分页尾文案 / G19 加载更多重试 / G20 Toast / G24 底部占位 | 涉及 wxml 或 JS 逻辑，后续批次 |
| G25 旧表单类 `.form-label/.form-input` 并存 | 仍被 `upload-proof`/`refund-apply` 使用，迁移需改 wxml |
| G26 图片删除按钮 `-12rpx` 越界 | 属 wxml 内联样式层面，留给后续 |
| G27 卖家侧「平台服务费」应 `--danger`、「应结算金额」应 `--primary-deep` | 设计稿 p10 已确认（`<b style="color:var(--danger)">− ¥8.40</b>`、`.kv.total b` primary-deep）；本批未分配，未改 |
| G31 `agreement` 页自建 `.h1{18px/500}`、`login` 自建 48px 按钮 | 这两处**恰好已符合设计稿**（500 字重 / 96rpx），无需改 |
| `.hot-item`（school-select 热门学校） | 视觉上是 chip 但类名独立，本批未纳入 G7；尺寸 `16rpx 30rpx` 未改 |
| `.field-line` | 全站 0 处使用（死代码，`min-height:104rpx / padding 0 32rpx` 未对齐） |
| `.search-input` 字号 32rpx vs 设计稿 14px | 与 J 的 iOS 缩放硬规则冲突，取 32rpx（`search` 页 input 更带 `focus="{{!searched}}"` 进页自动聚焦，缩到 28rpx 会立刻整页放大）；如需按设计稿缩到 28rpx，改 1 行/页 |
| `publish` 底部占位缺 52rpx | 内联 `style="height:180rpx"`，无类名 → 纯 CSS 无钩子。根因是 actionbar 与 tabBar 各算了一次 `env()`，可复用②的 `padding-bottom:20rpx` 写法一次修掉（需改 wxml 内联值） |
| `order-confirm` 底部占位缺 4rpx（2px） | 同上，影响可忽略，随第二批一起处理 |
| `app.wxss .safe-bottom` 为死代码 | 全站 wxml 0 引用（组件已改名 `.tb-safe`），建议随通用工具类整理删除 |
| `.empty .btn{width:360rpx}`（R3） | 设计 p24 的 `.empty .btn` 无 width（auto + `padding:0 18px`）；本轮未改（不在 6 项内），如需对齐改 `width:auto;padding:0 36rpx` 一行 |
| `.empty-btn` 76rpx vs 设计稿 p24 的 48px 主按钮 | 按审查报告 G10「按钮 38px」与指令取 76rpx；如需 48px 改这一行即可 |
| `.tag` 未加 `line-height:1` | 设计稿 `.tag{line-height:1}`，本仓靠 flex 居中没有差异，本批不引入新属性 |
| `.price-cny` 24rpx/500 vs 设计稿 12px/400 | 未在本批清单，未改 |
| `pages/messages/index.js` 未读回写 tabBar | 该页 `loadUnread()` 只 `setData` 到自身 + 调 `wx.setTabBarBadge`（自定义 tabBar 下无效），**没有** `getTabBar().setData({unread})`。已由组件 `attached()` 兜住"进页就有角标"，但"在消息页读完后退回别的 tab，红点仍亮"要等下次 tab 切换重新 attach 才消失。彻底修需改该页 js（1 行），不在本批授权范围 |
| `wx.setTabBarBadge`（messages 页） | 自定义 tabBar 下该 API 无效，属 G27 之外的死调用；建议下一批随上面那行一起清掉 |

## 复核回修（第 2 轮，QA 复核后）

> 依据：`document/design/mobile-ui-fix-batch1-verify.md`（QA 复核：14/14 组形式落地，3 处假修点 + 4 处回归）。
> 本轮 7 处改动，**全部最小改动**；其中 1 处需动 wxml（类名），已在文中标明。

### ① profile 头像方向错（本批唯一"改坏"项，P1）— 已改

| 项 | 值 | 依据 |
|---|---|---|
| 旧（第 1 轮我改成的） | `88rpx / font 30rpx`（44px／15px） | 错：按全局 `.avatar` 同步，**漏了 p16 的页面级覆写** |
| 改回前的原始值 | `100rpx / font 40rpx`（50px／20px） | 差 6px |
| **新（本轮）** | **`112rpx / font 36rpx`（56px／18px）** | `design/p16-profile.html` `<style>` 内：`.me .avatar{width:56px;height:56px;font-size:18px}` |

第 1 轮把 50px 改成 44px，方向反了（离设计 6px→12px）。本轮按 p16 覆写取 **56px**。渐变底 / `#A8441F` / `flex:none` 保留。

**p16 其余页面级覆写核对结果**（按要求一并核了，未擅自扩大改动面）：

| p16 覆写 | 设计值 | 本仓现状 | 处理 |
|---|---|---|---|
| `.me .avatar` | 56px / 18px | 本轮改为 112rpx / 36rpx | ✅ 本轮改 |
| `.me{padding:8px 0 4px}` | 8 / 4px | `.head{padding:32rpx 26rpx}`（16/13px） | ⏸ 已在 QA「四、遗留项」表，属第二批 |
| `.me h1{18px/500}` | 18px | `.cell-title` 30rpx（15px） | ⏸ 同上（且需改 wxml 结构） |
| `.stat b{18px/500}` | 18px | `.grid .num` 38rpx（19px） | 差 1px，不动 |
| `.stats{grid 4 列 + 分隔线}` | grid | `.grid{display:flex}` + flex:1 | 视觉等价，不动 |
| `.schoolchip` | 学校胶囊 | 无此元素 | 缺失区块，后续批次（需 wxml） |
| `.income` 收益卡（`.income b` 22px 主色 + 34px 按钮） | 有 | **无** | 缺失区块，后续批次（需 wxml） |

### ② 求购页主按钮被 tabBar 吃掉（P0 加剧）— 已改，**纯 CSS，未改 wxml**

`pages/wanted/index.wxss` 新增（页面级覆写，无需给 wxml 加 `above-tabbar` 类）：

```css
.actionbar {
  bottom: calc(132rpx + constant(safe-area-inset-bottom));
  bottom: calc(132rpx + env(safe-area-inset-bottom));
  padding-bottom: 20rpx;   /* 安全区已被下方 tabBar 吃掉，不重复留白 */
}
```

- `bottom` 抬到 tabBar 顶边；`padding-bottom` 收回 20rpx 是关键——否则操作栏自身再算一次 `env()`，在刘海机上虚高 34px，反过来把列表最后一条顶掉（实测：不收回时内容被遮 23px）。
- 实测（headless 渲染 + `getBoundingClientRect()`，safe=0 与 safe=34 两组）：
  | 状态 | actionbar 与 tabBar 重叠 | 操作栏可见高 | 内容预留余量 |
  |---|---|---|---|
  | 修复前 safe=0 | **66px** | 可见 **3px** | 77px |
  | 修复后 safe=0 | **0** | **69px 全可见** | 11px |
  | 修复前 safe=34 | **100px** | 可见 **3px** | 77px |
  | 修复后 safe=34 | **0** | **69px 全可见** | 11px |

**全站 actionbar 与 tabBar 共存普查**（9 个页面有 `.actionbar`）：

| 页面 | 是否 tab 页 | 是否已避让 |
|---|---|---|
| `wanted` | ✅ has-tabbar | **本轮修复**（页内 CSS） |
| `publish` | ✅ has-tabbar | ✅ 本来就有 `class="actionbar above-tabbar"`，正确 |
| order-confirm / order-detail / product-detail / publish-wanted / refund-apply / upload-proof / wanted-detail | ❌ 非 tab 页 | 不需要避让（无 tabBar） |

→ **只有 wanted 一页需要避让，已闭环，没有其它漏网页面。**

### ③ 空态字重漏了 8 页（L 组覆盖不足，P2）— 已改

`app.wxss` 第十一节兼容层：

| 选择器 | 旧 | 新 |
|---|---|---|
| `.empty .main` | `font-size: 30rpx; font-weight: 500` | **`font-size: 28rpx; font-weight: 400`** |

第 1 轮只改了 `.empty-title`，而 wanted / search / my-orders / favorites / my-income / my-listings / school-select / messages **8 页走的是兼容层 `.empty .main`**，这 8 页的字重回调此前等于没做。`color` 继承 `--ink`，无需声明（`.empty .main` 本就无 color）。

### ④ 搜索框口径错配（P2）— 已改，且**纠正了复核结论里两处不准**

先纠正事实（以设计稿原文为准）：

1. **p04 的字号是 14px，不是 12px**：`.searchfield{...height:38px;border-radius:12px;padding:0 12px}` 里的 `12` 是**圆角与内距**，字号来自 `.searchfield span{font-size:14px}`（`p04b` 直接 `font-size:14px`）。指令里的 "12px 字" 是把圆角值当字号了。
2. **p01（school-select）用的不是 `.searchfield`，而是 `.searchpill`**（`design/p01-school-select.html:45` `<div class="searchpill mt16">`）→ 44px 高 / 14px 圆角 / 14px 内距。**我第 1 轮给 school-select 的 88rpx/28rpx/28rpx 本来就是对的**，不该回成 76/24。

| 文件 | 选择器 | 旧 | 新 | 设计依据 |
|---|---|---|---|---|
| `search` | `.search-input` | `height 88rpx` / `radius 28rpx` / `padding 0 28rpx` | **`height 76rpx`**（38px）/ **`radius 24rpx`**（12px）/ **`padding 0 24rpx`**（12px） | p04 `.searchfield` |
| `school-select` | `.search-input` | `88 / 28 / 28rpx` | **不动**（仅补注释说明依据） | p01 `.searchpill` |

**字号两页都保留 32rpx（16px），未按设计稿降到 14px**——理由（与 J 的硬规则同源）：

- 两页都是**真实 `<input>`**，而设计稿里 `.searchfield` / `.searchpill` 是 `<div>` 假输入框，不受 iOS 缩放规则约束；
- `pages/search/index.wxml:3` 该 input 带 **`focus="{{!searched}}"`**，**进页面即自动聚焦** → 若字号 <16px，iOS(WKWebView) 会立刻把整页放大，这是肉眼可见的功能缺陷，比 2px 字号差严重；
- 这与本批 J 组的强制口径一致（`.input/.textarea` 必须 32rpx）。
- 如需严格照设计稿：把两页 `.search-input` 的 `font-size` 改 `28rpx` 即可，1 行/页，但会牺牲防缩放。

### ⑤ 底部占位未与 safe-area 联动（R4，P2）— 已改（1 处真 bug），其余**实测无需改**

`pages/product-detail/index.wxss`：

| 选择器 | 旧 | 新 |
|---|---|---|
| `.actionbar-holder` | `height: 140rpx` | **`calc(140rpx + constant/env(safe-area-inset-bottom))`** |

其余页面的内联占位普查（`grep height:1xxrpx`）——**逐页算过，结论是只有上面这 1 处是真缺陷**：

| 页面 | 占位 | 占位 + 页面底部 padding | 需求（actionbar 136rpx + safe） | 结论 |
|---|---|---|---|---|
| product-detail | 140rpx | 180rpx | 204rpx（safe=68） | ❌ 缺 24rpx → **本轮修复** |
| order-detail / publish-wanted / refund-apply / upload-proof / wanted-detail | 180rpx 内联 | 220rpx | 204rpx | ✅ 富余 16rpx，**不改**（改内联需动 wxml，收益为负） |
| publish（tab 页 + above-tabbar） | 180rpx 内联 | 132+40+180 = 352rpx | 268+2×safe = 404rpx（safe=68） | ⚠ 缺 52rpx → 见下 |
| order-confirm | 160rpx 内联 | 200rpx | 204rpx | ⚠ 缺 4rpx（2px），可忽略 |
| wanted（tab 页） | 160rpx 内联 | 132+160 = 292rpx | 268rpx + safe | ✅ 本轮修了 actionbar 后仍够，富余 24rpx |

- 内联 `style="height:180rpx"` 的元素**没有类名**，纯 CSS 无钩子，要补 safe-area 必须改 wxml 内联值 → 除 product-detail 外收益不足，**未动**，登记给第二批（`publish` 的 52rpx 缺口与 `order-confirm` 的 4rpx 缺口）。
- `publish` 缺口的根因是 `.actionbar` 与 tabBar 各自都算了一次 `env()`（与 ② 同源）：第二批可复用 ② 的写法（`padding-bottom: 20rpx`）一次修掉。

### ⑥ 组件 `.safe-bottom` 与 app.wxss 同名撞车（P2）— 已改

| 文件 | 旧 | 新 |
|---|---|---|
| `custom-tab-bar/index.wxss` | `.safe-bottom { ... }` | **`.tb-safe { ... }`** |
| `custom-tab-bar/index.wxml` | `<view class="tabbar safe-bottom">` | **`<view class="tabbar tb-safe">`** |

- 选了**改名**而不是删：`app.wxss` 的 `.safe-bottom` 是给页面用的通用工具类，组件根节点继续用它会在 `styleIsolation:shared` 下与组件内同名规则抢优先级（谁生效取决于层叠顺序）。改专属名后语义自证，未来也不会再撞。
- 附带发现：`app.wxss` 的 `.safe-bottom`（`padding-bottom: calc(24rpx + env())`）在**全站 wxml 里 0 引用**，属死代码，建议第二批随通用工具类整理一起删（本轮未删，避免影响后续新页面）。
- `.app.json` 的 `tabBar` 配置不受影响（自定义 tabBar 下原生配置仅占位）。

---

## 自检结果

```
$ cd miniprogram && python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check custom-tab-bar/index.js
(index.js syntax OK)

$ grep -rn "font-weight: *600" app.wxss custom-tab-bar/index.wxss
app.wxss:83:.strong { font-weight: 600; }
app.wxss:263:  font-size: 20rpx; font-weight: 600; line-height: 1;   ← .badge

$ grep -rn "font-weight: *600" pages/
(none)

$ grep -rn "safe-bottom" custom-tab-bar/        # 只剩注释里的说明
custom-tab-bar/index.wxss:31（注释）
$ grep -n "primary-deep" app.wxss     # .price 已不在其中
--primary-deep 变量定义 + .btn-soft/.chip-soft/.tag/.btn.ghost-green/.tag-primary（均为 soft 底按钮/标签，非金额）

$ grep -rn "shadow-card" app.wxss pages/*/index.wxss
app.wxss:54:  --shadow-card: ...   ← 仅变量定义，0 处使用
```

## 回归风险（按担心程度排序）

1. **`box-sizing` 全局化**：所有「定宽 + 左右 padding」的按钮/胶囊实际外宽变小（如 `.empty .btn` 440→360rpx）。已静态核查全部该组合，无「高 + 垂直 padding」冲突项，但**必须目视过一遍 P03/P08/P14 列表页与所有空态**。
2. **`.tag` 变胶囊**：影响 18 页、出现频次最高；`border-radius:999rpx` 在 `height:40rpx` 下等价 `20rpx` 圆角，理论上安全，但成色标签贴图片边缘时会出现"两端半圆"视觉跳变。
3. **tabBar 增高 16px**：三处联动已同改（`has-tabbar` / `safe-tabbar` / `actionbar.above-tabbar`），风险集中在 **iOS 带 safe-area 机型**——`.safe-bottom` 的 `padding-bottom` 从裸 `env()` 改成 `calc(12rpx + env())`，总高仍是 `132rpx + safe`，但**必须真机确认** 5 个 tab 页最后一条不被遮、发布页操作栏与 tabBar 不叠。
4. **`.empty-icon` 96rpx**：home/category 的空态图标从 21px 跳到 48px，空态整块高度会明显变化（`padding` 又从 70px 收到 56px，部分抵消），需目视。
5. **红点**：旧写法（挂在 mask 元素上）经 headless 渲染**确认完全不显示**，已按批准改成挂在 `.ti-icon-wrap` 上并**渲染验证通过**；残余风险只剩"真机上 `attached()` 拉未读数的时机"——若后端未登录返回 401，静默不显示角标（预期行为）。
6. `.btn` 88→96rpx：底部 actionbar 内两个按钮并排的页面（order-confirm / product-detail / publish）操作栏会高 8rpx，与 `.actionbar` 的 `padding:20rpx` 叠加后底栏约高 136rpx，需确认不会盖住内容（原有 `.actionbar-holder` 140rpx 仍够）。
