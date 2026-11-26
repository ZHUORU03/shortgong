# 第一批（S1）修复复核

> 复核人：QA（只读，未改任何源码）｜基准：`design/assets/app.css` + `design/p01–p24` ｜换算：设计 1px = 2rpx
> 复核方式：`app.wxss` 全局值 → 全量 grep `pages/*/index.wxss` + `custom-tab-bar/index.wxss` 同名覆写 → 逐页 wxml 结构核对 → 设计稿原值比对

## 结论

**14/14 组形式上全部落地，无一处"改了等于没改"的完全假修；但存在 3 处方向错/覆盖不到（1 处是回退），4 处回归，1 处功能遮挡被本批加剧。** 可进入第二批，但 profile 头像与 wanted 操作栏须先回修。

| 指标 | 数 |
|---|---|
| A–N 组落地 | 14 / 14（其中 M 的红点部分未生效、H 的 profile 分支方向错） |
| 假修 / 覆盖不足 | 3 处（L 覆盖 2/10 页、H 方向错、E 口径错配） |
| 回归 | 4 处（P0×1 加剧、P1×1、P2×2）+ 1 项需真机确认 |

## 一、落地核查（A–N 逐项）

| 组 | 落地 | 证据（文件:行 + 实际值） | 假修点 |
|---|---|---|---|
| A | ✅ | `app.wxss:70` `view,scroll-view,swiper,button,input,textarea,picker{border-box}`。全仓普查「定宽/定高 + padding」仅 `.form-textarea{height:240rpx;padding:24rpx}` 一例，而该组类**已 0 引用**（`form-input/form-textarea/form-label` 全站无 wxml 使用）→ 无收缩副作用。P03 溢出已修：`category/index.wxml:1` `class="page cat-page"`，`.cat-page{height:100vh}` + `.page{padding-bottom:40rpx}` 在 border-box 下总高 = 100vh ✓ | — |
| B | ✅ | `app.wxss:76-78,168,437` 全 500；`.strong:83`/`.badge:263` 保留 600；`pages/` 全量 grep `font-weight:600` = 0；`custom-tab-bar:65` `.ti.on .ti-text` 400 | — |
| C | ✅ | `.price:279-283` = `--ink`/500；`.fprice`(favorites:6)/`.oprice`(my-orders:11,order-detail:7)/`.gprice`(search:12)/`.lprice`(my-listings:8) 均无 color（继承 ink）、500、tabular；`.wbudget`(wanted:7, wanted-detail:8) 已 `--ink`；`my-income:6 .sum-num` = `--primary-deep`（G27 例外） | — |
| D | ✅ | `.btn:198` 96rpx；`.btn-sm:208` 76rpx/20rpx/26rpx；`.btn-lg:210` 104rpx；兼容层 `.btn.sm:502` = 76rpx/26rpx/20rpx/`0 28rpx`，与 `.btn-sm` 逐属性同值 | — |
| E | ✅ | `.searchpill:363-369` 88/28/28rpx；`home:54-61` `.search-icon` 36rpx、`.search-ph` 28rpx（页面覆写已同步，否则 14px 被子类压回 13.5px） | ⚠ 口径错配见「二-③」 |
| F | ✅ | `.tag:244-250` 40rpx / 999rpx / `0 14rpx` / 400 / 20rpx；`.tag-*` 只改色，无形状重复声明 | — |
| G | ✅ | `.chip:227-235` 70rpx、`0 28rpx` | — |
| H | ⚠ | `app.wxss:462-469` 88rpx / 30rpx / 渐变 / `#A8441F` ✓；`avatar-sm:470` 64rpx/26rpx ✓ | ❌ **profile 方向错，见「二-①」** |
| I | ✅ | `.cell:172-181` 104rpx、`0 28rpx`、`::after left:28rpx`（三处同步，分隔线起点与文字对齐） | — |
| J | ✅ | `.field:298` 28rpx 0；`.flabel:305-310` 26rpx/400；`.input,.textarea:316-321` **32rpx**；`::placeholder:322` 30rpx | — |
| K | ✅ | `.kv:535` 14rpx 0；`product-detail:187-193 .kv` 也是 14rpx 0（页面覆写与全局一致，非冲突） | — |
| L | ⚠ | `.empty:375-379` 112rpx/40rpx；`.empty-icon:380` 96rpx+`--hint`+.6（`icons.wxss` 的 `.mk-icon` 42rpx 同优先级且被 `@import` 在前 → 96rpx 生效 ✓）；`.empty-title:381` ink/400；`.empty-btn:385` 76rpx/26rpx/20rpx | ⚠ **仅覆盖 2/10 页，见「二-②」** |
| M | ✅ | `custom-tab-bar:20-22` 132/16/12rpx；`:29-34` `.safe-bottom` 132rpx+safe / `12rpx+safe`；`:48-50` `.ti` `--sub`；`:89-99` `.pub` `--primary` / `-32rpx`；`app.wxss:133-141,452-457` 三处联动 132rpx 全部同步。几何复核：`align-items:flex-start` 下 item 顶 8px、距底 14px、`.pub` 凸起顶 ≈ -1px，与设计 `.tabbar{66px;pb:6px}`+`.pub{-16px}` 完全吻合 | ⚠ 红点未生效（工程师已登记） |
| N | ✅ | 全仓 grep `shadow-card` = 仅 `app.wxss:54` 变量定义，**0 处引用**；`home:167 .pcard`、`category:113 .item` 已无阴影；剩余 `box-shadow` 全部为 inset 描边 / `.pub` / `--shadow-float` / logo / gallery-back，符合登记 | — |

## 二、假修点（改了但视觉不变 / 改错方向）

| # | 位置 | 现象 | 原因 | 级别 |
|---|---|---|---|---|
| ① | `pages/profile/index.wxss:4` `.avatar` | 44px/15px，**比改前的 50px 离设计更远 6px** | 按全局 `.avatar` 44px 同步，但设计稿 p16 有页面级覆写 `.me .avatar{width:56px;height:56px;font-size:18px}` → 应为 **112rpx/36rpx**。审计 G9 只取了全局值，漏了 p16 覆写 | P1（回归） |
| ② | `app.wxss:541` `.empty .main` | 空态主文案仍 30rpx(15px)/**500**，设计 `.empty p` = 14px/**400** | 本批改的是 `.empty-title`（只有 home/category 用），wanted/search/my-orders/favorites/my-income/my-listings/school-select/messages **8 页走兼容层 `.main`**，未被同步 → 字重回调在这 8 页等于没做 | P2 |
| ③ | `search:4` / `school-select:2-4` `.search-input` | 44px/14px 圆角/14px 内距 | 照搬 home 的 `.searchpill` 口径，但这两页对应设计 p04 `.searchfield{height:38px;border-radius:12px;padding:0 12px}` → 现为 +6/+2/+2px。原 24rpx 圆角反而是对的 | P2 |
| ④ | `custom-tab-bar:72-86` 红点 | 规则已写但**不可见** | `.ti-icon` 是 mask 元素，`::after` 被裁剪；且 `index.wxml:16` 仍直接挂 `dot`、`index.js` 无 `unread` 同步 | 待工程师完成后二次验证 |

## 三、回归问题

| # | 位置 | 现象 | 原因 | 级别 | 建议 |
|---|---|---|---|---|---|
| R1 | `pages/wanted/index.wxml:36` | 底部「发布求购」被 tabBar 覆盖，**可见区从 28rpx 降到 4rpx（≈2px）**，基本点不到 | tabBar 100→132rpx，而该页 `.actionbar`（`bottom:0`、z-index 800）未加 `above-tabbar`（850）。已登记 P20/P0，但本批显著加剧 | **P0（加剧）** | 下一批首件：`class="actionbar above-tabbar"`（wxml 1 处），并复核 160rpx 占位 |
| R2 | `profile` 头像 | 见二-① | 同 | P1 | 改 `112rpx` + `font-size:36rpx` |
| R3 | `.empty .btn`（`app.wxss:543`） | 定宽 360rpx(180px) 且优先级(0,2,0)压过 `.empty-btn`，home/messages 的按钮也被固定成 180px；box-sizing 后实际宽度 208→180px（工程师报的 440→360 未计入 `.btn.sm` 的 `0 28rpx`） | 设计 p24 `.empty .btn` **无 width**（auto + `padding:0 18px`） | P2 | 改 `width:auto;padding:0 36rpx`，或 `min-width:360rpx` |
| R4 | `product-detail:288 .actionbar-holder` 140rpx；其余 7 个 actionbar 页靠 160/180rpx 内联占位 | 非安全区：136 vs 140 够用；**iPhone 全面屏：136+68=204rpx > 140rpx → 底部约 32px 内容被遮**（改前 196 vs 140，本批 +8rpx） | `.btn` 96rpx 后 actionbar = 20+96+20+safe，占位未随 safe-area 联动 | P2 | `height: calc(140rpx + env(safe-area-inset-bottom))`，内联占位同理 |
| R5 | `app.wxss:138 .has-tabbar` | 132rpx 与 tabBar 等高，页面底部呼吸留白由 20rpx→0（设计 `.content` 底距 20px） | padding-bottom 只够"不遮"，没留缝 | P3 观察 | 当前 5 页末块自带内距（`list-end` 40rpx / `card` 28rpx），未见实际遮挡；若下批加严可写 `calc(152rpx + env())` |
| R6 | `custom-tab-bar:29 .safe-bottom` | 与 `app.wxss:127 .safe-bottom`（`24rpx+safe`）同名同优先级（组件 `styleIsolation: shared`，app.wxss 会进入组件）。若 app 胜出，item 距底 28→40rpx（凸起不受影响），总高仍 132rpx+safe | 类名撞车，靠层叠顺序取胜 | P2 待真机 | 改类名 `.tb-safe`，或写 `.tabbar.safe-bottom` 提优先级 |

已排除的伪风险（记录以免下批重复排查）：
- `.tag` 变胶囊**无命中**：13 处 `.tag` 全在文字行内，成色角标走独立类（`home:177 .pthumb-cond` 8rpx、`category:126 .itemthumb-cond` 6rpx），未贴图被裁。
- `.empty-icon` 21→48px **无溢出**：10 个空态页均无固定高度容器。
- `.btn` 88→96rpx 对 3 个固定底栏页的占位影响见 R4，不额外新增遮挡。
- `.form-textarea` 定高+内距的收缩**已失效**（类 0 引用）。

## 四、仍偏差 ≥2px 的遗留项（归入下批）

| 页面 | 元素 | 设计稿 | 修复后实际 | 差 |
|---|---|---|---|---|
| profile | `.me .avatar` | 56px / 18px | 44px / 15px（88rpx/30rpx） | **-12 / -3px** |
| profile | `.head`（设计 `.me`）内距 | 8px / 4px | 16px / 13px（32rpx/26rpx） | +8 / +9 |
| category | `.itemthumb` | 76px | 88px（176rpx） | +12 |
| category | 列表价 `.price` | 14px | 17px（34rpx，全局 34rpx 未按列表页降级） | +3 |
| home | `.pcard` 圆角 | 16px（`--r`） | 12px（`--r-sm`=24rpx） | -4 |
| home | `.school-btn` / `.iconbtn` 高 | 44px（44px 手机点按最小值） | 36px（72rpx） | -8 |
| home | `.home-head` 上下内距 | 2 / 12px | 8 / 10px（16rpx/20rpx） | +6 / -2 |
| home | `.sect` margin | 20 / 10px | 16 / 9px（32rpx/18rpx） | -4 / -1 |
| search | `.search-input` 高/圆角/内距 | 38 / 12 / 12px | 44 / 14 / 14px | +6 / +2 / +2 |
| search | `.gcover` | 66px | 95px（190rpx） | +29（P04 已登记） |
| publish | `.actionbar` 高（含 `above-tabbar`） | 80px | 68px（136rpx，非安全区；本批已从 64→68） | -12 |
| detail | `.actionbar-holder` | 80px + safe | 70px（140rpx，无 safe 联动） | -10 / -34 |
| agreement | `.h1` | 22px（44rpx） | 18px（36rpx，页面覆写，仅字重同步了） | -4 |

设计稿自身冲突（需设计裁决，非工程错误）：
- `.empty` 上下内距：`assets/app.css` = 56px/20px，`p24-states.html` = 38px/16px → 本批取 app.css。
- `.empty-icon`：app.css = 52px，p24 = 48px → 本批取 p24。

## 五、给主理人的判断

**可以进入第二批，但先做 2 个 5 分钟回修 + 1 个确认：**

1. **必改（P1，1 行）**：`profile/index.wxss .avatar` → 112rpx / font 36rpx。现在是把头像改小了 12px，属于本批唯一"改坏"的项。
2. **必改（P0 加剧，1 个类名）**：`wanted/index.wxml` 的 `.actionbar` 加 `above-tabbar`。求购页主转化按钮现在只剩 2px 可见。
3. **需确认（P2，代码不用改但要么改要么明确接受）**：`.empty .btn` 定宽 180px vs 设计 auto；`.safe-bottom` 同名冲突需在真机（带 safe-area 机型）上看一眼 item 距底是 28 还是 40rpx。

**可以带进下批、不阻塞**：L 组补 `.empty .main`（8 页字重 500→400）、`search/school-select` 的 `.search-input` 回 p04 口径（38px/12px）、R4 占位与 safe-area 联动、`.tag` 无需处理。

**不要标"已修"**：tabBar 红点（等 `index.wxml` 加非 mask 包裹层 + `index.js` 同步 `unread`，完成后我做二次验证）。

**质量评价**：静态落地质量高于预期——53 处改动逐项核到值，页面级覆写的"吃掉全局"陷阱只中 1 处（profile 头像，且是判断错而非漏看），`.tag/.chip/.cell/.btn/.price` 这些高频类全站 0 处页面覆写冲突；工程师自述的 6 项回归风险中，有 4 项经复核**不成立**（tag 贴图、empty-icon 溢出、`.empty .btn` 缩水方向、form 类收缩）。

---

# 第二轮（回修验证）

> 范围：只看 6 项回修 + 红点 + 2 处事实分歧裁决。未重跑全量。复核方式：文件原文逐行读值，不采信自述。

## 〇、两处事实分歧的裁决

### 分歧 A：p04 搜索框字号 —— **工程师对，我上一轮错了**

`design/p04-search.html:10-12` 原文：

```css
.searchfield{flex:1;display:flex;align-items:center;gap:8px;height:38px;
             background:var(--soft-2);border-radius:12px;padding:0 12px;}
.searchfield span{font-size:14px;color:var(--ink);}
```

那个 `12` 出现两次，都是 `border-radius` 和 `padding`，**字号来自内部 span 的 14px**。我上轮把 padding 的 12px 误读成字号，判定错误，特此更正。

→ 结论：p04 搜索框设计值 = **38px / 圆角 12px / 内距 12px / 字号 14px**。字号 32rpx(16px) 是 +2px，但该 input 带 `focus="{{!searched}}"` 进页即聚焦，iOS <16px 会放大整页，**保留 32rpx 正确**（本条从 P2 降级为「已论证的接受项」）。
→ 附带修正第一轮报告「三、遗留项」表第 9 行：`search .search-input` 字号差应为 +2px（14→16），不是上轮隐含的 +4px。

### 分歧 B：p01 用的是 `.searchfield` 还是 `.searchpill` —— **工程师对，我上一轮错了**

`design/p01-school-select.html:45` 原文：

```html
<div class="searchpill mt16">
  <svg viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="M16.5 16.5 21 21"/></svg>
  <span>搜索学校名称</span>
</div>
```

确实用的是 app.css 的 `.searchpill`（44px / 圆角 14px / 内距 14px / 字号 14px），p01 的本地 `<style>` 里**根本没有 `.searchfield`**（该 `style` 块只定义了 `.wrap-h/.near/.sch/.prov/.more/.agree`）。

→ 结论：`school-select` 保持 88rpx / 28rpx / `0 28rpx` **本来就对**，第一轮我把它和 search 页混为一类，判错。**school-select 不需要回退，第 1 轮也没改错。**
→ 两页本就是两套规格：home/school-select 用 `.searchpill`（44px 胶囊矩形），search 用 `.searchfield`（38px）。回修后 `search` 走 76rpx/24rpx 正确，`school-select` 留在 88rpx/28rpx 也正确。

## 一、6 项回修逐项

| # | 状态 | 实际值（文件:行） | 说明 |
|---|---|---|---|
| ① | **✅ 到位** | `profile/index.wxss:5-12` `width/height:112rpx`、`font-size:36rpx`、渐变 `#FFE9E0→#FFCDBA`、`#A8441F`、`flex:none` | 全页仅此 1 条 `.avatar` 规则（grep 全文 3 命中全在此块的注释+规则），无更具体选择器（`.head .avatar` 之类）压回；页面 wxss 在后，胜过 `app.wxss:462`。与 p16 `.me .avatar{56px/18px}` 完全吻合 |
| ② | **✅ 到位** | `wanted/index.wxss:17-21` `bottom: calc(132rpx + constant/env(safe-area-inset-bottom))`、`padding-bottom: 20rpx` | `padding-bottom` 确已收回到 20rpx（裸值，不带 env）✓。定位仍继承 `app.wxss:442` 的 `position:fixed`，页面规则只覆盖 `bottom/padding-bottom` → calc 有效。改后：高度 = 20+96+20 = 136rpx，底边在 132rpx+safe → 占据 132…268rpx 区间，**完全高于 tabBar 顶边**；占位 = `has-tabbar` 132+safe + 内联 160rpx = 292+safe ≥ 需求 268+safe，富余 24rpx ✓。刘海机不再虚高 34px（这是对的：安全区已被下方 tabBar 吃掉，操作栏自己不该再吃一次） |
| ③ | **✅ 到位** | `app.wxss:543` `.empty .main { margin-top:20rpx; font-size:28rpx; font-weight:400 }` | 28rpx(14px)/400 与 `.empty-title:381`、设计 `.empty p{14px/400}` 三者同口径 ✓。8 个页面（wanted/search/my-orders/favorites/my-income/my-listings/school-select/messages）的 `<view class="main">` 均为 `.empty` 直接子节点 → 命中 ✓。**pay-result 未被误伤**：其 `<view class="main">` 父级是 `.page` 而非 `.empty`（已逐行核 wxml），`.empty .main` 不匹配，仍保持 36rpx/500 ✓；`pay-result/index.wxss:2` 也未被改动 |
| ④ | **✅ 到位（且方向正确）** | `search/index.wxss:6` `height:76rpx; border-radius:24rpx; padding:0 24rpx; font-size:32rpx` | 按分歧 A 的裁决，76/24/24 与 p04 `.searchfield`（38px/12px/12px）精确吻合（1px=2rpx）。字号 32rpx 保留正确（见分歧 A） |
| ⑤ | **✅ 到位（账户已独立验算）** | `product-detail/index.wxss:290-293` `height: calc(140rpx + constant/env(safe-area-inset-bottom))` | 独立验算工程师的「220 ≥ 204」：需求 = 20+96+20+68(刘海 safe) = **204rpx**；5 个 180rpx 占位页（order-detail / upload-proof / refund-apply / publish-wanted / wanted-detail）根节点均为 `class="page"` → `.page{padding-bottom:40rpx}` 叠加 = **180+40 = 220rpx**，富余 16rpx ✓ **三个被点名的页面都真的够**。product-detail 改后 = 140+safe+40 = 180+safe = 248rpx，富余 44rpx ✓。**唯一例外**：`order-confirm` 内联占位是 **160rpx**（不是 180）= 160+40 = 200rpx < 204rpx，**刘海机短 4rpx（2px）**，非刘海机富余 64rpx。级别 P3，可留待第二批顺手改成 180rpx |
| ⑥ | **✅ 到位且彻底** | `custom-tab-bar/index.wxss:34-39` `.tb-safe`；`index.wxml:1` `class="tabbar tb-safe"` | 全仓 wxml grep `safe-bottom\|tb-safe` → **仅 1 命中 `tb-safe`**，组件内无 `.safe-bottom` 残留 ✓。顺带确认：`app.wxss:127 .safe-bottom` 现在**全站 wxml 0 引用**（第一轮 R6 的优先级撞车风险随之彻底消解，不再是"待真机确认"项） |

## 二、红点专项

**结论：已修好**（静态条件全部满足，无「表面改了但不渲染」的残留风险点）。

| 检查项 | 结果 |
|---|---|
| wxml 结构 | ✓ `index.wxml:18-20`：`<view class="ti-icon-wrap {{bell && unread>0 ? 'dot':''}}"><view class="mk-icon icon-{{icon}} ti-icon"></view></view>`。红点类挂**外层普通 view**，mask 图标在**内层**——正是正确的绕法，红点不再处于被裁剪的子树上 |
| 包裹层是否会裁切 | ✓ 向上查：`.ti`（`:41-51`）无 `overflow`，`.tabbar`（`:13-27`）无 `overflow`，`page` 无 → `::after` 的 `right/top:-2rpx` 外溢 1px 不会被裁 |
| 尺寸与设计值 | ✓ `:83-93`：`12rpx` 圆点、`--danger`、`box-shadow: 0 0 0 3rpx var(--card)` 白环、`right/top:-2rpx`，与 T-series 登记值一致 |
| 定位基准 | ✓ `.ti-icon-wrap{position:relative;display:flex;flex:none}`，宽高由子级 `.ti-icon` 44rpx 撑开 → `::after` 相对 22px 图标框定位，与设计红点贴图标右上角一致；`display:flex` 不改变它在 `.ti`（column+gap4rpx）中的占位 → **布局零回归** |
| js 取值链路 | ✓ `index.js:17` `require('../../utils/request')` → `utils/request.js` 末尾 `module.exports = { api, ... }` 且 `api.get` 存在（`get:(path,data)=>...`）；`:41` `api.get('/messages/unread-count')` 与 `home/index.js`、`messages/index.js` **同一接口**；字段 `d.total` 与 `home/index.js` 的 `unread.total || 0` 口径一致 ✓ |
| 失败兜底 | ✓ `.catch(()=>{})` 静默，未登录不显示角标，符合预期 |
| setData 时机 | ✓ `lifetimes.attached()` 拉一次（5 个 tab 页首帧都有值，补上了"只有 home 会 push"的缺口）；增量由 `home/index.js` 的 `getTabBar().setData({unread})` 负责；`:44-46` 仅在变化时 setData，避免切换抖动 |

残留的唯一不确定性（非缺陷）：`attached` 时若 token 尚未就绪，首次拉取会失败并静默 → 该次进入无角标，需等 home 的增量刷新。这属于时序取舍，不是 bug，真机看一次即可。

## 三、新确认项

`app.wxss:127 .safe-bottom` 全站 wxml **0 引用** ✓ 确认为死代码（原先唯一使用方是 tabBar 组件根节点，已改 `.tb-safe`）。建议第二批清理时连同 `.safe-tabbar`（同样 0 引用）一起删，或明确保留给未来页面，避免下一个组件再撞名。

## 四、放行判断

**第一批可以收口。**

- 6 项回修 **6/6 全部到位**，无"改一半"或"改错方向"，且③⑤两项做过反向验证（pay-result 未误伤、三个被点名页面独立验算够用）。
- 红点 **已修好**，可以从「不要标已修」转正；遗留一个真机目视项（首页未登录/首帧时序）。
- 两处分歧**工程师均正确**，我第一轮的两条判定（search 字号 12px、school-select 用 `.searchfield`）作废并已在上文更正；对应的两条 P2 建议同时撤回——`school-select` 不需要回退，`search` 字号不需要再降。
- 收口后仍挂账、但**不阻塞第一批**的：`order-confirm` 占位 160→180rpx（P3，2px）、`.empty .btn` 定宽 180px vs 设计 auto（P2，需目视）、profile 头部内距 +8/+9px、category 缩略图 +12px、home `.pcard` 圆角 -4px / 点按区 36px 等第一轮已登记的遗留项 → 全部并入第二批。
- 第一轮结论中需修订的只有一处统计口径：回归从「4 处 + 1 待真机」变为「4 处，其中 R6 已消解、R2 已修复」。
