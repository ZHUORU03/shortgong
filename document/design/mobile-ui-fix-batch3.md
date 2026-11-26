# UI 修复第三批 · 首启与浏览链路（P01 / P02 / P03 / P04）

> 范围：仅 `pages/school-select/`、`pages/home/`、`pages/category/`、`pages/search/`。
> **未改** `custom-tab-bar/`、`app.json`、`app.wxss`、`utils/`。
> 规格来源：`mobile-ui-audit-batchA.md`（P01/P02/P03/P04 四张表）+ `design/p01-school-select.html`、`p02-home.html`、`p03-category.html`、`p04-search.html`、`p04b-search-idle.html`。
> 换算：设计 1px = 2rpx。自检：`页面 24 · tabBar 5 · 错误 0`，四个 js `node --check` 通过。

| 页 | 改动文件 | 自检 |
|---|---|---|
| P01 school-select | wxml / wxss / js（整页重建） | ✅ |
| P02 home | wxml / wxss / js（局部） | ✅ |
| P03 category | wxml / wxss / js（局部） | ✅ |
| P04 search | wxml / wxss / js（整页重建） | ✅ |

---

# 一、P01 选择学校

## 1.1 逐项落地

| # | 区块 | 设计稿规格 | 改后实现 |
|---|---|---|---|
| 1 | 页头引导 `.wrap-h` | `h1` 24px/500 + `p` 12px `--sub`（`margin-top:8px`），容器 `padding:8px 0 0` | `.wrap-h` 16rpx 顶 / `.wrap-h .h1` 48rpx·500 / `.wrap-h-p` 24rpx `--sub` |
| 2 | 定位推测卡 `.near` | 白卡 + 36px 圆角方块 + 定位图标 + 「定位推测 · 地址」+「进入」 | **原位改为「热门推荐」卡**（第 2 轮）：白卡 / 72rpx 方块（radius 20rpx）/ `icon-location` 38rpx / 学校名 28rpx / 副行 22rpx「热门推荐 · 共 N 件在售」/「进入」pill。数据用 `hot[0]` + `GET /schools/{id}.onSaleCount`，**不写「定位推测」、不编地址** |
| 3 | 分组头 `.prov` | `margin:18px 0 8px`；`b` 12px/500 `--sub` + `letter-spacing:.06em`；`span` 11px `--hint` 共 N 所 | `.prov` 36rpx 0 16rpx；`.prov-b` 24rpx/500/`.06em`；`.prov-n` 22rpx；N = **`item.total`**（分组真实总数。⚠️ 第 2 轮加了组内截断后，不能再用 `item.schools.length`，那会显示成 5） |
| 4 | 学校行 `.sch` | `padding:13px 14px; gap:12px`；首字母块 34px radius 10px（`--soft`/`--primary-deep` 12px）；主名 14px/**400**；副行 11px `--hint`；chev 16px **图标** | `.sch` 26rpx 28rpx / gap 24rpx；`.ini` 68rpx radius 20rpx（内容取 `shortName`，回退名称前两字）；`.sch-name` 28rpx/400；`.sch-sub` 22rpx；chev 换成 `icon-right` 32rpx **图标**（原来是文本 `›`） |
| 5 | 「查看全部学校 ›」`.more` | 12px `--primary-deep` 居中 `padding:14px 0 0` | 已补；分组 > 6 且未搜索时显示，点击展开全部（`showAll`），搜索时自动展开 |
| 6 | 客服兜底 | 11px `--hint` 居中 `margin:16px 0 0` | `.kefu` 22rpx，文案与设计稿一致 |
| 7 | **底部协议条 `.agree`** | 白底 + 1px 上边框 + `padding:12px 16px 22px` + `gap:10px`；勾选框 18px radius 5px 主色；文案 11px/1.6，协议名 `--primary-deep` | fixed 底栏 + 安全区内距；`.cb` 36rpx radius 10rpx（未选中为描边、选中为主色实底 + `icon-check`）；`.agree-p` 22rpx；协议名可点 → agreement 页。**真勾选**：`agreed` 存 data + `mk_school_agree` 本地留存；**未勾选时点学校行 toast「请先阅读并同意用户协议」并阻断**；页面底部预留 200rpx 防遮挡 |
| 8 | 搜索框 | `.searchpill`：44px / radius 14px / `--soft-2` / `padding:0 14px` / 18px 图标 / 14px 占位 | `.searchpill` 88rpx / 28rpx / `--soft-2` / 0 28rpx；`icon-search` 36rpx；占位 28rpx（输入文本 32rpx 防 iOS 缩放） |
| 9 | 骨架 | p24 §2：骨架尺寸须与真实行一致 | `.sk-prov` 24rpx 高 + `.sk-row` 134rpx（≈ 真实行高），替换原来的 88rpx |
| 10 | 空态 | p24 §1 线性图标 | emoji 🏫 → `icon-empty-box` 96rpx |

## 1.2 P01 缺数据 / 偏差清单

| # | 项 | 缺什么 | 现处理 |
|---|---|---|---|
| 1 | **定位推测卡 `.near`** | `SchoolVO.Item` 只有 `id/name/shortName/city/isHot`，**没有经纬度**；`SchoolController` 也没有 nearby 接口；`wx.getLocation` 拿到坐标后无处匹配 | **不写「定位推测」**（编地址是假数据）；原位改用真实热门数据渲染成同构卡片，见 1.1 #2。若后端补 `GET /schools/nearby?lat=&lng=`，把 `nearSchool` 换成定位结果即可（改 3 行） |
| 2 | 学校行副行「在售 128 件 · 1,204 位同学」 | 列表不返回这两个计数（只有 `GET /schools/{id}` 的 `Detail.onSaleCount`，逐个查 = N 次请求） | 显示 `city`；建议 Item 增补 `onSaleCount`（`studentCount` 若无统计口径可先不做） |
| 3 | 分组头「北京 · 热门」 | 接口按**拼音首字母**分组，不是省份；`Item` 无 `province` | 显示「A · 共 N 所」（N 真实），不编省份名；如需按省分组，后端 `Group` 需带 `province` |
| 4 | 热门学校 chips | 设计稿无此区块 | **第 2 轮已移除 chips，改为设计稿位置的「热门推荐」单卡**（同一份 `hot` 数据，不再占首屏一整行） |
| 5 | 协议同意留痕 | 后端无同意记录接口 | 本地 `mk_school_agree`（换设备不继承）；正式合规建议后端补一条 `POST /user/agreements` |

---

# 二、P02 首页

| # | 项 | 设计稿 | 改后 |
|---|---|---|---|
| 1 | 分区标题 | `<b class="h3">本校在售 128</b>` 15px/500 | `<text class="h3">{{countText}}</text>`（30rpx/500）；数量来自 **`GET /schools/{id}.onSaleCount`**（商品流 `/products` 无总数，不能用 `list.length` 冒充）；拿不到时只显示「本校在售」，**不显示 0**（0 会被误读成没货） |
| 2 | 「全部」chip 选中态 | 主色实底 + 白字 | 加 `on` 类；**并在本页 wxss 补 `.chip.on`**（全局只有 v2.0 命名的 `.chip-on`，wxml 用的是 v1.1 的 `chip on`，不补就完全没有选中视觉） |
| 3 | 商品卡 meta | 「李同学 · 28 楼 · 2 小时前」 | `metaText = [sellerName, meetPlace, timeText].filter(Boolean).join(' · ')`，当前只有时间 → **只显示时间**，见缺口 #1 |
| 4 | 商品卡金额 | 16px `--ink` | 页面级 `.prow{font-size:32rpx;font-weight:500;color:var(--ink)}`（全局 `.price` 34rpx） |
| 5 | `.home-head` | `padding:2px 0 12px` | `4rpx 0 24rpx` |
| 6 | `.school-btn` | 高 44px、17px/500、箭头 16px | 88rpx / 34rpx·500 / 32rpx（点击区从 36px 提到契约要求的 44px） |
| 7 | 消息铃铛 | 44×44px；红点 `right/top:9px`、6px、白环 1.5px | `.iconbtn` 88rpx；`::after` 18rpx / 12rpx / `0 0 0 3rpx var(--bg)` |
| 8 | 分类行 | `.cats{margin:14px -16px 0;padding:0 16px 2px}` | `margin:28rpx -32rpx 0; padding:0 32rpx 4rpx` |
| 9 | 求购条 | radius 14px、`margin-top:14px`；`b` 13px/500；`.go` 12px / `padding:6px 12px` / 400 | 28rpx / 28rpx；标题 26rpx·500；`.go` 24rpx / `12rpx 24rpx` / 400 |
| 10 | 商品卡圆角 / 阴影 | 16px、无阴影 | `border-radius:32rpx`（阴影第一批已删） |
| 11 | 成色角标 | `left/top:8px; padding:4px 6px; radius:6px; bg .88; color #5A4A42` | 16rpx / `8rpx 12rpx` / 12rpx / `.88` / `#5A4A42`，字重 400 |
| 12 | 分区行间距 | `.sect{margin:20px 0 10px}` | `.sect-bar{margin:40rpx 0 20rpx}` |
| 13 | 排序文字 | 12px / 箭头 14px / gap 4px | 24rpx ✓ / 28rpx / 8rpx |
| 14 | 列表尾 | 「已经到底啦 · 换个分类看看」 | 文案已改 |

**P02 缺数据 / 偏差**

| # | 项 | 缺什么 | 现处理 |
|---|---|---|---|
| 1 | 商品卡 meta 的卖家与地点 | `ProductVO.ListItem` 只有 `id/title/price/origPrice/cover/condLevel/condText/schoolId/isFavorite/rankTime/createTime`，**没有卖家昵称、没有地点** | 只显示时间；代码已按「有就拼、没有就省略」写好，后端补 `sellerName` / `meetPlace` 即自动生效，无需再改前端 |
| 2 | 收藏角标 | 设计稿商品卡无收藏角标（audit #16） | **保留**（`isFavorite` 是真实状态，未在指令中要求去掉），登记为偏差 |

---

# 三、P03 分类

| # | 项 | 设计稿 | 改后 |
|---|---|---|---|
| 1 | **左栏贴边（P0）** | `.rail` 从 x=0 起 | `.cat-page{padding-left:0;padding-right:0;padding-bottom:0}` 覆盖 `.page` 的 32rpx；左栏底 `#fff`，从屏幕左边缘起 |
| 2 | 顶部返回 + 搜索行 | `flex; padding:2px 16px 10px; gap:8px`：返回 44×44（图标 22px）+ searchpill `flex:1;height:38px;radius:14px` + 13px 文案 | `.topbar` 4rpx 32rpx 20rpx；`.back` 88rpx（图标 44rpx，`margin-left:-20rpx` 让图标视觉贴边）；`.searchpill` 76rpx/28rpx/`--soft-2`/`icon-search` 32rpx + 26rpx「搜本校闲置」，点击进搜索页 |
| 3 | 二级筛选 chips | `.chips{margin:0 -2px 6px}`：全部/考研/外语/计算机/公考 | **未实现，见缺口 #1**（分类接口没有二级结构） |
| 4 | 左栏底色 / 选中态 | 栏底 `#fff`；选中行底 `--bg`、字 `--ink` 500；竖条 3px、上下内缩 15px | `.cats{background:#fff}`；`.cat-item.on{background:var(--bg);color:var(--ink);font-weight:500}`；`::before` `6rpx` 宽 + `top/bottom:30rpx`（50px 行高 → 20px 竖条） |
| 5 | 左栏行 | `height:50px; padding-left:14px; font-size:13px` | 100rpx / 28rpx / 26rpx；宽度 184rpx（92px） |
| 6 | 左栏数量角标 | 设计稿无 | **按设计稿移除**（audit #6：设计稿没有该元素且 9.5px 低于可读下限）。数据仍在 `categories[].onSaleCount`，如需可挪到右侧标题处 |
| 7 | 右侧面板 | `padding:10px 12px 20px` | `20rpx 24rpx 40rpx` |
| 8 | 排序行 | `gap:14px; 12px; padding:4px 2px 10px`；选中 `--primary-deep` 500；**无装饰线** | gap 28rpx / 24rpx / `8rpx 4rpx 20rpx`；选中改 `--primary-deep` + 500；**删掉下划短线** |
| 9 | 条目 | `padding:10px; gap:10px; radius:12px; margin-bottom:8px`，无阴影 | 20rpx 20rpx / gap 20rpx / 24rpx / `gap:16rpx`（阴影第一批已删） |
| 10 | 缩略图 | 76×76px | `.itemthumb` 152rpx（原 176rpx） |
| 11 | 标题 | 12px/1.4 | 24rpx / 1.4 |
| 12 | 金额 | 14px，继承 `.price` → `--ink` | `.item-price` 28rpx/500/`--ink`（页面级覆盖 `.price` 的 34rpx） |
| 13 | 副信息 | 「张同学 · 图书馆自提」10px | `metaText` 同 P02 口径，当前只显示时间 |
| 14 | 尾文案 | 「已经到底啦」 | 已改 |

**P03 缺数据 / 偏差**

| # | 项 | 缺什么 | 现处理 |
|---|---|---|---|
| 1 | **二级筛选 chips** | `CategoryVO.Item` 只有 `id/name/icon/onSaleCount`，**没有 children / 子分类**；后端也没有子分类表（`ct_category` 仅 10 行且 `parent_id` 全为 0，设计稿里的「外语/计算机/公考」连一级分类都不存在） | **不做**：这不是前端能解决的，需产品先建二级分类体系（子分类表 + `Item.children` 或 `GET /categories/{id}/children`）。前端拿到 children 后补这条 chips 约 15 行 |
| 2 | 条目副信息卖家与自提点 | `/products` 列表项无这两个字段 | 只显示时间（同 P02） |

---

# 四、P04 搜索（两态）

## 4.1 有结果态

| # | 项 | 设计稿 | 改后 |
|---|---|---|---|
| 1 | 顶部搜索栏 | `height:52px; padding:0 16px; gap:8px`：返回 44×44（图标 22px）+ 输入框 `height:38px; radius:12px; --soft-2; padding:0 12px`（图标 16px / 文字 14px）+ **「取消」14px `--sub`** | `.searchnav` 104rpx + 32rpx 内距；`.back` 88rpx/44rpx 图标；`.searchfield` 76rpx/24rpx/`--soft-2`/24rpx 内距 + `icon-search` 32rpx；`.cancel` 28rpx `--sub`（点击返回） |
| 2 | 「本校 N 件」 | `margin-left:auto`、12px `--hint` | `.hit` 24rpx，N 取 `/products/search` 的 **`total`**（真实） |
| 3 | 排序项 | 「最新」「价格」+ 升降序三角；选中 `--ink`/500 | 两项；「价格」点击在 `PRICE_ASC`⇄`PRICE_DESC` 间切换，三角用 border 绘制、激活侧变 `--ink`；选中字 `--ink`/500 |
| 4 | 排序行排版 | `gap:18px; 13px; padding:2px 0 12px` | gap 36rpx / 26rpx / `4rpx 32rpx 24rpx` |
| 5 | 结果容器 | **一张白卡包多条**，首末条切圆角，条目间 1px `--line` | `.rescard` 白卡 radius 32rpx + `overflow:hidden`，`.res + .res::before` 1px 分隔线（起点 28rpx 与内距对齐） |
| 6 | 缩略图 | 66×66px | `.res-cover` 132rpx（原 190rpx） |
| 7 | 文本顺序 | 标题 13px/1.45 → meta 11px `--hint` → 金额 15px | 已按此顺序重排（原来是「标题 → 金额 → 学校名」），金额 30rpx/500/`--ink` |
| 8 | 条目内距 | `padding:12px 14px; gap:12px` | 24rpx 28rpx / gap 24rpx |
| 9 | CTA 卡 | `padding:18px; radius:16px; margin-top:12px`：13px `--sub` + ghost-green 38px 按钮 | `.cta` 36rpx/32rpx/24rpx + `.cta-btn` 76rpx；文案「没找到想要的？让本校同学帮你留意」+「发布求购「{{kw}}」」 |
| 10 | 底部说明 | 11px `--hint` 居中 `margin-top:16px` | `.foot-hint` 22rpx/32rpx |
| 11 | 空结果态 | p24 §1：线性图标 + 主副文案 + 按钮 | emoji 🔍 → `icon-empty-box` 96rpx + `.empty-title/.empty-desc` + `.btn.btn-sm` |

## 4.2 未输入态

| # | 项 | 设计稿 | 改后 |
|---|---|---|---|
| 12 | 占位文案 | 「搜本校闲置：书名、型号、关键词」 | 已改（进入后搜过则收短为「搜本校闲置」） |
| 13 | 历史标题行 | 13px/500 + 右侧「清空」12px `--sub` | `.sect-h` 26rpx/500 + `.sect-more` 24rpx；「清空」清 storage 并清空列表 |
| 14 | 历史 chips | 12px、`padding:6px 12px`、`gap:8px` | `.hist-chip` 24rpx / `12rpx 24rpx` / gap 16rpx（覆盖全局 chip 的固定高度） |
| 15 | 空历史 | 整块隐藏 | `wx:if="{{history.length}}"` 整块隐藏，「还没有搜索记录」已删 |
| 16 | 「本校热搜」 | 标题 13px + 「今天」+ 白卡 4 行 | **未实现，见 4.3 缺口 #1** |
| 17 | 「最近成交」 | 标题 13px + 「按校内热度」+ 2 列 grid | **已实现（第 2 轮补做）**：`GET /categories` 的 `onSaleCount` 降序前 6，2 列 grid，副行「本校 N 件在售」，零编造 |
| 18 | 底部说明 | 11px `--hint`「输入后会实时提示本校有多少件」 | `.idle-hint` 22rpx（放在历史块下方；历史为空时也显示，作为功能预告） |

## 4.3 P04 缺数据 / 偏差

| # | 项 | 缺什么 | 现处理 |
|---|---|---|---|
| 1 | **本校热搜** | 后端无热搜/关键词接口（`ProductController` 只有 `GET /products`、`/search`、`/mine`、`/{id}`、`/{id}/contact`） | **整块不渲染**。建议 `GET /products/hot-keywords?limit=4` → `[{kw, count}]`，前端补这块约 25 行 |
| 2 | 最近成交 | 无「成交榜」接口 | **第 2 轮已 1:1 还原**：设计稿副行原文是「本校 N 件在售」，要的是在售数 → 取 `GET /categories` 的 `onSaleCount` 降序前 6，2 列 grid，零编造 |
| 3 | 结果 meta「杨同学 · 东门 · 昨天」 | 列表项无卖家/地点（同 P02 缺口 #1） | 只显示时间 |
| 4 | 输入框字号 | 设计稿 14px | 输入本体 32rpx(16px) 防 iOS 聚焦缩放（本页 `focus="{{!searched}}"` 进页即聚焦），占位按设计稿 28rpx |
| 5 | 光标闪烁 caret | 设计稿输入框内有主色 caret 动效 | 用系统原生光标（自绘光标会与真实输入态冲突），未实现 |

---

# 五、跨页面共性偏差（同一处改一次即可修复多页）

| 项 | 说明 |
|---|---|
| `.chip.on` 缺全局规则 | `app.wxss` 只有 v2.0 命名 `.chip-on`，而 `home` / `my-orders` 的 wxml 用的是 v1.1 写法 `chip on` → 选中态完全无视觉。本批按约束在**页面级**补齐（home、my-orders 已各补一条）；根治应在 `app.wxss` 补一条 `.chip.on`，等下一批统一处理 |
| 商品卡 meta 缺卖家/地点 | P02 / P03 / P04 三处同源，后端 `ProductVO.ListItem` 补 `sellerName` + `meetPlace` 后三页自动生效（前端已按「有就拼、没有就省略」写好） |

## 复核回修（第 2 轮，QA 复核后）

> 依据：QA 复核（P03/P04 零偏差；P01/P02 各 1 处 P1，其中 1 处是本批引入的回归）+ 主理人对两处「过度保守」的判定。
> 仍然只改这四个页面目录，未碰 `custom-tab-bar/`、`app.json`、`app.wxss`。

### 1. 首页错误态「重新加载」点不动（P1，本批引入的回归）— 已改

`bindtap="refresh"` 会把**事件对象**当作 `silent` 参数传入（truthy），于是 `if (!silent) this.setData({ loading: true, error: false })` 整段不执行 → 即使请求成功也停在错误态。

```js
onRetry() { this.refresh(false) }     // 显式传 false
```
wxml 重试按钮改绑 `onRetry`。同页的 `onPullDownRefresh` 走的是无参调用（`silent` 为 undefined），不受影响。

### 2. P01 首屏行数 235 → 26（P1，性能）— 已改

V5 学校数据已 1365 所、`/schools` 不分页，原实现 `COLLAPSED_GROUPS=6` 只是限制「组数」，**组内全量**，首屏仍渲染 235 行。

| 项 | 旧 | 新 |
|---|---|---|
| 组内行数 | 全量（A29+B59+C82+D41+E1+F23 = **235 行**） | 每组 `slice(0, 5)` → **26 行**（5+5+5+5+1+5） |
| 组内展开 | 无入口 | 组内超过 5 所时，该组底部出「查看本组全部 N 所 ›」，点了**只展开该组** |
| 「查看全部学校」 | 展开全部分组（每组仍全量 → 一次上千行） | 展开全部分组，但**每组仍只 5 行**，逐组点开 |
| 实现 | — | `_groupLimit`（letter → 上限）存在实例上，`applyGroups()` 统一算 `schools/total/moreCount` |

首屏 `setData` 体积同比例下降（约 300KB → 30KB 量级）。搜索时分组自动全量，但组内仍按 5 行截断。

### 3. 协议条补《隐私政策》+ 热区 ≥44px（合规）— 已改

- 文案补为「我已阅读并同意《校园集市用户协议》与《隐私政策》，并了解选校后只展示本校同学的闲置」，两个协议名都可点（均跳 `pages/agreement/index`；页内锚点区分留给协议页改造）。
- 勾选框**视觉仍 18px**，外层新增 `.cb-hit`（88rpx = 44px 热区）承载点击，`margin:-26rpx` 抵消占位 → 视觉位置不变、布局不变。

### 4. 「最近成交」按设计稿 1:1 还原（撤销上一轮的砍块）— 已改

上一轮判断「`/products` 是在售不是成交，语义不能顶替」——**这个理由站不住**：设计稿 p04b 该卡片的副行原文就是「本校 9 件在售」，要的本来就是在售数。

| 项 | 规格 | 实现 |
|---|---|---|
| 标题行 | 「最近成交」13px + 右侧「按校内热度」12px | `.sect-h` 26rpx/500 + `.sect-more` 24rpx |
| 容器 | 2 列 grid `gap:8px` | `.guess{grid-template-columns:1fr 1fr; gap:16rpx}` |
| 单元格 | `padding:12px 13px; radius:12px` 白底 | 24rpx 26rpx / 24rpx |
| 主行 | 13px `--ink` | 分类名 26rpx |
| 副行 | 11px `--hint`「本校 N 件在售」 | `本校 {{count}} 件在售` 22rpx |
| 数据 | — | `GET /categories` 的 `onSaleCount` **降序前 6**，0 的不展示；点击进该分类页 |

> 标题沿用设计稿「最近成交」，但内容是**在售数**（设计稿原意），不宣称成交量。

### 5. 定位卡 → 「热门推荐」卡（撤销上一轮的整块不做）— 已改

原判断「没有经纬度/没有 nearby 接口」仍成立，但**不必整块留空**：位子用真实 `hot` 数据填，语义诚实。

| 元素 | 实现 |
|---|---|
| 卡片 | 白卡 `padding:28rpx` / `radius:var(--r)` / `margin-top:32rpx`（= 设计 `.near`） |
| 左侧方块 | 72rpx（36px）/ `radius 20rpx` / `--soft` 底 / `icon-location` 38rpx `--primary-deep` |
| 主行 | 学校名 28rpx（取 `hot[0].name`） |
| 副行 | 「热门推荐 · 共 N 件在售」22rpx `--hint`（N 来自 `GET /schools/{id}.onSaleCount`；取不到则只显示「热门推荐」） |
| 右侧 | 「进入」pill（`padding:14rpx 26rpx` / 12px / radius 999 / 主色）→ 走原来的选校逻辑（含协议校验） |
| 文案纪律 | **不出现「定位推测」、不出现任何地址** |

同时**移除原来的「热门学校」chips 行**（设计稿无此区块，且与这张卡同源，留着等于同一条信息渲染两次）。

### 6. 二级筛选 chips：确认不做，写进文档 — 已补充

`ct_category` 仅 10 行、`parent_id` 全为 0，设计稿里的「外语/计算机/公考」连一级分类都不存在。**这需要产品先建二级分类体系**（子分类表 + `Item.children`），不是前端能硬做的；已在该页缺口表中写明，不再尝试用一级分类顶替。

### 第 2 轮自检

```
$ python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check pages/school-select/index.js && node --check pages/home/index.js \
  && node --check pages/category/index.js && node --check pages/search/index.js
全部通过
```

---

## 自检

```
$ cd miniprogram && python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check pages/school-select/index.js && node --check pages/home/index.js \
  && node --check pages/category/index.js && node --check pages/search/index.js
全部通过
```
