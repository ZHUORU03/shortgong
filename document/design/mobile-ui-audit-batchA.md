# 移动端 UI 审查 · 批次 A（P01–P08）

> 审查方式：逐文件读源码比对（设计稿 `design/p*.html` + `design/assets/app.css` vs `miniprogram/pages/**` + `miniprogram/app.wxss`）。
> 换算基准：设计稿画布 375×812px；小程序 375px 屏宽下 **1rpx = 0.5px**（设计稿 1px = 2rpx）。
> 令牌/组件基准表见 `document/design/mobile-ui-audit-baseline.md`（本次沿用其判定口径，不复述已确认的 token 对齐项）。
> 级别：`P0` 一眼可见（区块缺失/错色/错位/文案不符）；`P1` 尺寸间距字号偏差 ≥2px；`P2` 1–2px 微差或规范问题。

---

## 全局类问题（多页共性，只报一次）

| # | 问题 | 设计稿 | 小程序 | 影响面 | 级别 |
|---|---|---|---|---|---|
| G1 | 标题字重系统性偏粗 | `.h1/.h2/.h3` = 22/17/15px，**font-weight:500** | `.h1/.h2/.h3` = 44/34/30rpx(=22/17/15px)，**font-weight:600** | 全站所有标题、`.sect-title`(32rpx=16px/600)、`.sheet-title` | P1 |
| G2 | `.price` 颜色 + 字重 | `--ink #241712`，`font-weight:500`，`letter-spacing:-.3px` | `--primary-deep #DB4500`，`font-weight:600`，`-0.6rpx` | 首页/分类/搜索/详情/订单所有金额 | **P0** |
| G3 | `.btn` 高度 | `height:48px` | `88rpx = 44px` | 所有主按钮 | P1 |
| G4 | `.btn.sm` 高度/圆角 | `38px` / `10px` | `68rpx = 34px` / `--r-xs = 16rpx = 8px` | 空态按钮、筛选按钮、`share-btn` | P1 |
| G5 | `.searchpill` 形状 | `height:44px; border-radius:14px`（圆角矩形） | `height:84rpx = 42px; border-radius:999rpx`（全胶囊） | 首页、分类页顶栏 | P1 |
| G6 | `.tag` 形状与高度 | `height:20px; padding:0 7px; border-radius:999px; font-size:10px; font-weight:400` | `36rpx = 18px; padding:0 12rpx = 6px; border-radius:8rpx = 4px; font-size:20rpx = 10px; font-weight:500` | 成色/状态/本校标签，全站 | P1 |
| G7 | `.chip` 高度 & 内边距 | 无固定高，`padding:7px 14px; font-size:13px` → 实测高 ≈35px | `height:60rpx = 30px; padding:0 26rpx = 13px` | 首页分类、分类页筛选、订单状态、搜索历史 | P1 |
| G8 | `.seg` 底色与选中态 | 底 `#F6F1EE`、`padding:4px`、`gap:6px`；选中 = **白底 + ink 字 + 500** | 底 `--card` 白、`padding:6rpx`；选中 = **主色实底 + 白字** | 我的订单买卖切换（P08）、其它分段控件 | **P0** |
| G9 | `.avatar` 尺寸与底色 | `44px`，`linear-gradient(145deg,#FFE9E0,#FFCDBA)`，字色 `#A8441F`，`15px/500` | `96rpx = 48px`，纯色 `--soft`，字色 `--primary-deep`，`36rpx = 18px` | 商品详情卖家卡、我的页 | P1 |
| G10 | `.empty` 图标尺寸与主文案色 | 图标 `52px`（p24 规范 48px）、主文案 `14px / --ink`、按钮 `38px/13px/radius 10px` | 图标走 `.mk-icon` 默认 `42rpx = 21px`（**小 27px**）、主文案 `28rpx = 14px / --sub`、按钮 `34px/radius 8px` | 首页、分类、搜索、订单 | P1 |
| G11 | 部分空态用 emoji 代替线性图标 | p24 §1：线性图标 48px + 60% 透明 | `🏫 / 🔍 / 🧾 / ✅ / 😕 / ⏳`（system emoji，跨机型渲染不一致，且无 60% 透明线性风格） | P01/P04/P08/P07 | P1 |
| G12 | 卡片投影 | 契约 §4 明令 **卡片无阴影无描边** | `.pcard/.item/.ocard` 均加 `box-shadow: var(--shadow-card)` | 首页商品卡、分类条目、订单卡 | P2 |
| G13 | 缩略图占位体系 | `.thumb.v1–v4` 四套渐变 + 40% 线性 glyph + `.cond` 角标 | 仅 `.thumb-box{background:--soft-2}` 一元底色，无 v1–v4 区分 | 全部商品/订单缩略图（真实图未加载时全站同一块米色） | P1 |
| G14 | `.cell` 行高与内边距 | `min-height:52px; padding:12px 14px; gap:12px`，分隔线 `left:14px` | `min-height:108rpx = 54px; padding:0 32rpx = 16px`，无 gap，分隔线 `left:32rpx = 16px` | 学校列表（P01）、设置类页 | P1 |
| G15 | `.field` / `.flabel` / `.input` | `padding:14px 0`；label `13px/400 --sub`；input **16px**（契约 §3 防 iOS 缩放硬规则） | `24rpx = 12px 0`；label `24rpx = 12px/500`；input `30rpx = 15px` | 确认订单、发布类页 | P1 |
| G16 | `.kv` 行内边距与标签色 | `padding:7px 0`；label `13px / --sub` | `padding:8rpx = 4px 0`；label 常写 `24rpx = 12px / --hint` | 确认订单、支付结果、商品详情 | P2 |
| G17 | `.sect` 语义与 `.sect-bar` 间距 | `.sect` = flex 两端对齐，`margin:20px 0 10px` | `.sect` 仅 `margin-top:40rpx = 20px`（无 flex）；标题行用 `.sect-bar`，`margin:36rpx(18px) 0 18rpx(9px)` | 全站分区标题 | P2 |
| G18 | 分页尾文案 | 各页不一：「已经到底啦 · 换个分类看看」(P02)、「已经到底啦」(P03)、「没有更多订单了」(P08) | 统一「没有更多了」/「— 没有更多了 —」 | P02/P03/P08 | P2 |
| G19 | 缺「加载更多失败重试」 | p24 §3：「刚才没连上服务器」+ 主色「点此重试」 | `onReachBottom` 的 `catch` 只 `setData({loadingMore:false})`，无任何提示 | 首页/分类/订单/搜索 | P1 |
| G20 | Toast 样式 | 深色 `rgba(20,33,28,.86)`、13px、`padding:11px 18px`、`radius:10px`；错误态左侧 3px 红色标记 | 全部走原生 `wx.showToast`（位置/尺寸/无红色标记） | 全站 | P2 |
| G21 | 自定义 tabBar 高度与未选中色 | `height:66px`；`.ti` = `56×44px`、`gap:3px`、`color:--sub`、图标 `21px`；`.pub` = `46×46px`、**`--primary`**、`margin-top:-16px` | `height:100rpx = 50px`（**-16px**）；`.ti` = `flex:1`×`88rpx=44px`、`gap:4rpx=2px`、`color:--hint`（**偏浅**）、图标 `44rpx = 22px`；`.pub` = `92rpx = 46px`、**`--primary-bright`**、`margin-top:-36rpx = -18px` | 5 个 tab 页 | **P0**（发布按钮错色）/ P1（其余） |
| G22 | tabBar 选中文字加粗 | 设计稿 `.ti.on` 只换色，字重不变 | `.ti.on .ti-text{font-weight:600}` | 5 个 tab 页 | P2 |
| G23 | 无全局 `box-sizing` 重置 | `design/assets/app.css` 首行 `*{box-sizing:border-box}` | `app.wxss` 只在 `.input/.textarea/.form-input` 局部设了 `border-box`，**无全局重置** | 凡「显式宽/高 + padding」的元素都会比设计稿宽/高出一圈；分类页 `.cat-page{height:100vh}` 叠加 `.page{padding-bottom:40rpx}` 直接溢出视口 20px | P1 |

---

## 页面：P01 选择学校

**结论**：**明显不一致**（缺 6 个区块，页面从「选校引导页」退化为「搜索 + 列表」）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 页头引导区 `.wrap-h` | `h1 "先选你的学校"` 24px/500 + `p` 12px `--sub` `margin-top:8px`，`padding:8px 0 0` | **完全缺失** | 首屏没有标题与说明，用户不知当前在做什么 | **P0** |
| 2 | 定位推测卡 `.near` | 白卡 `padding:14px`、`radius:16px`、`margin-top:16px`；内含 36×36px 圆角方块(radius 10px) 定位图标 19px、「北京大学」14px、「定位推测 · 海淀区颐和园路 5 号」11px、右侧「进入」按钮(12px / `padding:7px 13px` / radius 999) | **完全缺失** | 少一条主转化路径 | **P0** |
| 3 | 省份分组头 `.prov` | `margin:18px 0 8px`；`b`「北京 · 热门」12px/500 `--sub` letter-spacing .06em；`span`「共 12 所」11px `--hint` | 用 `.sect-head` + `.sect-title`「{{item.letter}}」`32rpx = 16px / 600`，**无「共 N 所」** | 字号 +4px、字重 +200/600，且丢失省份总数 | P1 |
| 4 | 学校行 `.sch` | `padding:13px 14px`、`gap:12px`；左侧首字母块 `.ini` 34×34px radius 10px（`--soft` 底 / `--primary-deep` 字 12px）；主名 14px/**400**；副行「在售 128 件 · 1,204 位同学」11px `--hint` `margin-top:2px`；右侧 chev 16×16px 图标 | `.cell`：`min-height:108rpx = 54px`、`padding:0 32rpx = 16px`；**无首字母块**、**无在售/人数副行**（只有 `s.city` 单行 `22rpx = 11px` 城市）、chev 用文本 `›` | 行高 54px vs 67px（-13px）；缺少 34px 首字母块与数量文案；箭头非图标（字重/基线不受控） | **P0**（数量文案）/ P1 |
| 5 | 「查看全部学校 ›」 `.more` | 12px `--primary-deep`，`text-align:center`，`padding:14px 0 0` | **完全缺失** | 无「查看更多」出口 | **P0** |
| 6 | 客服兜底文案 | 11px `--hint` 居中 `margin:16px 0 0`：「没找到你的学校？加客服微信 campus_market，我们 3 个工作日内开通」 | **完全缺失** | 兜底路径缺失 | P1 |
| 7 | 底部协议条 `.agree` | `padding:12px 16px 22px`、白底 + 1px 上边框、`gap:10px`；勾选框 18×18px radius 5px 主色实底 11px ✓；文案 11px/1.6 `--hint`，协议名 `--primary-deep` | **完全缺失** | 首次进入无协议同意，合规缺失 | **P0** |
| 8 | 搜索框 | 设计稿 `.searchpill`：`height:44px`、`radius:14px`、底 `--soft-2`、`padding:0 14px`、内含 18px 搜索图标 + 14px 占位文字 | `.search-bar{padding:20rpx 0}` + `.search-input{background:var(--card); border-radius:24rpx = 12px; padding:22rpx 11px 28rpx 14px; font-size:32rpx = 16px}`，**无图标** | 底白卡 vs `--soft-2`、圆角 12 vs 14px、缺 18px 搜索图标、占位字号 16 vs 14px | P1 |
| 9 | 多出区块「热门学校」chips | 设计稿无此区块（只有定位卡 + 省份列表 + 查看全部） | `.hot-grid` + `.hot-item`（`--soft` 底、`padding:16rpx 30rpx`、radius 999、26rpx=13px） | 设计稿没有的区块，挤占首屏 | P2 |
| 10 | loading 骨架 | 设计稿无骨架稿（可接受） | 3 × `height:88rpx = 44px; margin:20rpx 0` | 与真实行高（54px）不一致，加载完成会跳动，违反 p24 §2「骨架尺寸须与真实内容一致」 | P2 |

---

## 页面：P02 首页

**结论**：**明显不一致**（结构还原度较高，但数量文案、选中态、卡片 meta 三处 P0）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 分区标题「本校在售 128」 | `<b class="h3">本校在售 128</b>`，15px/500（数量与文字同一行） | `<text class="sect-title">本校在售</text>`，`32rpx = 16px / 600`，**无数量** | 缺「128」，用户失去「本校有多少货」的关键信息；字号 +1px、字重 600 | **P0** |
| 2 | 分类胶囊「全部」选中态 | 第一个 chip 带 `.on`：主色实底 + 白字（`background:var(--primary); color:#fff`） | 所有 chip 都是基础 `.chip`（白底 + 1px `--line` 描边 + `--sub` 字），**「全部」没有 `on` 类** | 默认态无任何选中提示 | **P0** |
| 3 | 商品卡 meta | `.pm` 10px `--hint`，内容为 **「李同学 · 28 楼 · 2 小时前」**（卖家 + 地点 + 时间） | `.pmeta` 只渲染 `{{item.timeText}}`（仅时间） | 缺卖家与地点，信息量少 2/3 | **P0** |
| 4 | 商品卡金额 | `.pcard .prow .price{font-size:16px; color:var(--ink)}` | `.price` 全局 `34rpx = 17px / 600 / --primary-deep` | 字号 17 vs 16px、颜色深橙红 vs 近黑（G2） | **P0** |
| 5 | 顶部 `.home-head` | `padding:2px 0 12px` | `padding:16rpx(8px) 0 20rpx(10px)` | 上 8 vs 2px（+6px），下 10 vs 12px（-2px） | P1 |
| 6 | 学校切换 `.school-btn` | `height:44px`、`font-size:17px/500`、箭头 16×16px | `height:72rpx = 36px`、`.school-name 36rpx = 18px / 600`、箭头 `28rpx = 14px` | 高度 -8px（点击区 36px < 契约 44px）、字号 +1px、字重 600、箭头 -2px | P1 |
| 7 | 消息铃铛 `.iconbtn` | `44×44px`，图标 21×21px；红点 `right:9px; top:9px; 6×6px`，`box-shadow 1.5px` | `72rpx = 36×36px`，图标 21px ✓；红点 `right:12rpx=6px; top:6px; 14rpx=7px`，`shadow 4rpx=2px` | 点击区 -8px（36 < 44）；红点位置偏移 3px、直径 +1px | P1 |
| 8 | 搜索胶囊 | `height:44px; border-radius:14px; padding:0 14px; gap:8px`；图标 18px；文字 14px | `84rpx = 42px; border-radius:999rpx; padding:0 28rpx = 14px; gap:16rpx = 8px`；`search-icon 34rpx = 17px`；`search-ph 27rpx = 13.5px` | 高度 -2px、**圆角 14px → 全胶囊**（G5）、图标 -1px、字 -0.5px | P1 |
| 9 | 分类行上间距 | `.cats{margin:14px -16px 0; padding:0 16px 2px}` | `.chips-scroll{margin:20rpx = 10px -32rpx 0; padding:0 32rpx}` | 10 vs 14px（-4px），缺 2px 底部 padding | P1 |
| 10 | 求购条 `.wantedbar` | `padding:12px 14px`、`radius:14px`、`margin-top:14px`；`b` 13px/**500**；`i` 11px；`.go` 12px / `padding:6px 12px`，字重 400 | `padding:24rpx(12px) 28rpx(14px)` ✓、`radius:var(--r-sm) = 12px`、`margin-top:24rpx = 12px`；title `27rpx = 13.5px / 600`；go `padding:10rpx(5px) 22rpx(11px)`、`23rpx = 11.5px / 500` | 圆角 -2px、上间距 -2px、标题字重 600 vs 500、按钮 padding 各 -1px、字 -0.5px、多出 500 字重 | P1 |
| 11 | 排序文字 + 箭头 | `.filter` 12px `--sub`，箭头 14×14px，`gap:4px` | `.sect-sort` `24rpx = 12px` ✓ `--sub` ✓；箭头 `24rpx = 12px`，`gap:6rpx = 3px` | 箭头 -2px、gap -1px | P2 |
| 12 | 商品卡圆角 / 阴影 | `.pcard{border-radius:var(--r)=16px}`，**无阴影** | `border-radius:var(--r-sm) = 24rpx = 12px`，`box-shadow:var(--shadow-card)` | 圆角 -4px；多出阴影（违反契约 §4） | P1 |
| 13 | 商品卡标题 `.pt` | 13px/1.45，`height:38px`，`margin:0 0 6px` | `26rpx = 13px / 1.45` ✓，`height:76rpx = 38px` ✓，`margin-bottom:10rpx = 5px` | 下间距 -1px | P2 |
| 14 | 成色角标 `.cond` | `left:8px; top:8px; padding:4px 6px; radius:6px; background:rgba(255,255,255,.88); color:#5A4A42` | `left/top:14rpx = 7px; padding:6rpx(3px) 12rpx(6px); radius:8rpx = 4px; background:rgba(255,255,255,.92); color:var(--sub)` | 偏移 -1px、纵向 padding -1px、圆角 -2px、字色改用 `--sub` | P2 |
| 15 | 卡片底部文案 | 11px `--hint` 居中 `margin:18px 0 0`：「已经到底啦 · 换个分类看看」 | `.list-end{font-size:22rpx=11px}`：**「没有更多了」** | 文案不符（G18） | P2 |
| 16 | 收藏角标（多出） | 设计稿商品卡无收藏角标 | `.pthumb-fav` 白底圆 44rpx = 22px + 主色心形 13px，右上角 | 设计稿没有的元素 | P2 |

---

## 页面：P03 分类

**结论**：**明显不一致**（顶栏搜索、二级筛选整块缺失；左栏未贴边）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 顶部返回 + 搜索行 | `flex; padding:2px 16px 10px; gap:8px`：`.nav-back` 44×44px（图标 22px）+ `.searchpill` `flex:1; height:38px; radius:14px` + 13px「搜本校闲置」 | **完全缺失**（仅原生导航栏「分类」） | 页内无搜索入口，也没有页内返回，返回手势与设计稿不一致 | **P0** |
| 2 | 右侧二级筛选 chips | `.chips{margin:0 -2px 6px}`：`.chip.on`「全部」+「考研/外语/计算机/公考」，13px、`padding:7px 14px` | **完全缺失** | 少一层筛选维度 | **P0** |
| 3 | 左侧栏是否贴边 | `.rail{width:92px; flex:none; background:#fff}`，**从 x=0 起** | 根节点 `<view class="page cat-page">`，`.cat-page` 只覆盖 `height/flex/overflow`，**未重置 `.page{padding:0 32rpx 40rpx}`** → 左栏整体内缩 `32rpx = 16px` | 左栏左边缘出现 16px 底色缝，选中态左侧竖条也不在屏幕边缘，一眼可见 | **P0** |
| 4 | 左栏底色 / 选中反色 | 栏底 `#fff`；选中行底 `--bg`（米色）、字 `--ink`、500；左侧竖条 `width:3px`、`top/bottom:15px`（高 20px）、radius `0 2px 2px 0` | 栏底 `--soft-2`；选中行底 `--card`（白），字 `--ink`、**600**；竖条 `6rpx=3px` × `36rpx = 18px`、radius `0 6rpx 6rpx 0` | **底色与选中态整体反了**（设计稿：白栏+米行；小程序：米栏+白行）；竖条高 -2px；字重 600 | P1 |
| 5 | 左栏行高 / 内边距 / 字号 | `height:50px; padding-left:14px; font-size:13px` | `padding:32rpx(16px) 20rpx 32rpx 24rpx(12px)`，`font-size:26rpx = 13px` → 实测高 ≈ `106rpx = 53px` | 行高 +3px、左内边距 12 vs 14px（-2px） | P1 |
| 6 | 左栏数量角标（多出） | 设计稿左栏只有分类名 | `.cat-count{font-size:19rpx = 9.5px; color:--hint}` | 设计稿没有的元素，且 9.5px 低于可读下限 | P2 |
| 7 | 右侧面板内边距 | `padding:10px 12px 20px` | `padding:0 24rpx(12px)` + `.items{padding-bottom:24rpx(12px)}` | 上边距 0 vs 10px（-10px）、下 12 vs 20px | P1 |
| 8 | 排序行 | `gap:14px; font-size:12px; padding:4px 2px 10px`；选中 `color:var(--primary-deep); font-weight:500`；**无装饰线** | `gap:34rpx = 17px; font-size:25rpx = 12.5px; padding:24rpx(12px) 0 18rpx(9px)`；选中 `color:var(--primary)`(≠primary-deep) + `font-weight:600` + **下划短线 28rpx×5rpx** | gap +3px、上 padding +8px、选中色差一级、字重 600、**多出设计稿没有的下划线** | P1 |
| 9 | 商品条目 `.item` | `padding:10px; gap:10px; border-radius:12px; margin-bottom:8px`，**无阴影** | `padding:18rpx = 9px; gap:20rpx = 10px` ✓、`radius:24rpx = 12px` ✓、`gap` 用 `18rpx = 9px`、`box-shadow:var(--shadow-card)` | padding / 间距各 -1px；多出阴影 | P2 |
| 10 | 缩略图 | `width:76px; height:76px` | `.itemthumb{width:176rpx = 88px; height:88px}` | **+12px**（条目整体更高，右侧文字列被压缩） | P1 |
| 11 | 标题字号 | `.item p{font-size:12px; line-height:1.4}` | `26rpx = 13px / 1.45` | +1px | P2 |
| 12 | 金额 | `.item .price{font-size:14px}`（继承 `.price` → `--ink`） | `.price-sm = 28rpx = 14px` ✓，颜色 `--primary-deep` | 字号 ✓；颜色错（G2） | P1 |
| 13 | 副信息行 | `.hintline` 10px `--hint`：**「张同学 · 图书馆自提」**（卖家 + 自提点） | `.item-meta` `20rpx = 10px` ✓：**仅 `timeText`** | 缺卖家与自提点 | P1 |
| 14 | 成色角标（多出） | 分类页缩略图无角标 | `.itemthumb-cond` `18rpx = 9px`、radius `6rpx = 3px` | 设计稿没有的元素，9px 字过小 | P2 |
| 15 | 卡片底部文案 | 11px `--hint` 居中 `margin:10px 0 0`：「已经到底啦」 | `22rpx = 11px`：**「没有更多了」** | 文案不符（G18） | P2 |

---

## 页面：P04 搜索（两态：有结果 / 未输入）

**结论**：**明显不一致**（顶栏形态、结果列表结构、两态均缺 2 个以上区块）

### P04 有结果态

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 顶部搜索栏 `.searchnav` | `height:52px; padding:0 16px; gap:8px`：返回 44×44px（图标 22px）+ 输入框 `height:38px; radius:12px; background:--soft-2; padding:0 12px; gap:8px`（图标 16px、文字 14px `--ink`、主色光标 `1.5×16px` 闪烁）+ **「取消」14px `--sub`** | 原生导航栏 + `.search-bar{padding:20rpx 0}` + `.search-input{background:var(--card); border-radius:999rpx; padding:20rpx(10px) 30rpx(15px); font-size:30rpx = 15px}` | **无页内返回、无「取消」、无光标**；输入框 白底 vs `--soft-2`、全胶囊 vs radius 12px、字 15 vs 14px | **P0** |
| 2 | 排序行右侧「本校 2 件」 | `margin-left:auto; font-size:12px; color:--hint` | **完全缺失** | 用户无法确认搜索范围与命中量 | **P0** |
| 3 | 排序项文案 | 「最新」「价格（带上下三角箭头）」两项 | 「最新」「低价」「高价」三项 | 文案不符；设计稿的升降序三角箭头缺失 | P1 |
| 4 | 排序行排版 | `gap:18px; font-size:13px; padding:2px 0 12px`；选中 `--ink/500` | `gap:28rpx = 14px; font-size:26rpx = 13px; margin-bottom:20rpx = 10px`；选中 `--primary-deep/500` | gap -4px、下间距 10 vs 12px、选中色 `--primary-deep` vs `--ink` | P1 |
| 5 | 结果列表容器 | **一张白卡包多条**：`.card{padding:0; overflow:hidden}` + `.res` 首条上圆角 16px、末条下圆角 16px、条目间 1px `--line` | 每条独立 `.gcard{background:--card; border-radius:24rpx = 12px; margin-bottom:20rpx = 10px}` | 结构不同：整卡分组 → 一条一卡；圆角 12 vs 16px；无条目分隔线 | P1 |
| 6 | 条目缩略图 | `width:66px; height:66px` | `.gcover{width:190rpx = 95px; height:95px}` | **+29px**（列表密度骤降，一屏少 2–3 条） | **P0** |
| 7 | 条目内文本顺序 | 「标题 13px/1.45」→「11px `--hint`：**杨同学 · 东门 · 昨天**」→「金额 15px」 | 「标题」→「金额」→「`schoolName`（学校名）」 | **顺序错**（金额应在 meta 之下）+ meta 内容错（学校名 vs 卖家·地点·时间） | **P0** |
| 8 | 条目内边距 | `padding:12px 14px; gap:12px` | `.ginfo{padding:20rpx(10px) 24rpx(12px)}`，`.gcard` 无整体 padding | 上/下 -2px、左 -2px；无 `gap` | P1 |
| 9 | 标题字号 | 13px/1.45 | `28rpx = 14px`/1.45 | +1px | P2 |
| 10 | 金额字号 | `.res .price{font-size:15px; margin-top:6px}` | `32rpx = 16px / 500`，无 margin-top | +1px、缺 6px 上间距 | P2 |
| 11 | 「没找到想要的」CTA 卡 | `.cta{padding:18px; radius:16px; margin-top:12px}`：13px `--sub`「没找到想要的？让本校同学帮你留意」+ 按钮「发布求购「吉他」」(ghost-green sm，`height:38px`) | **完全缺失**（仅空态才有「发布求购」） | 有结果时也应有兜底转化入口 | **P0** |
| 12 | 底部说明 | 11px `--hint` 居中 `margin:16px 0 0`：「只搜索本校在售商品，他校商品需切换学校」 | **完全缺失** | 搜索范围的必要说明缺失 | P1 |
| 13 | 空结果态 | p24 §1 规范：线性图标 48px + 主文案 14px `--ink` + 副文案 12px `--hint` + 按钮「发布求购」 | `🔍` emoji（`104rpx = 52px` 字号）+ `.main` + `.sub` + `btn ghost-green sm`（34px） | emoji 非线性图标体系（G11）；按钮 34 vs 38px | P1 |

### P04b 未输入态

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 14 | 输入框占位文案 | 「搜本校闲置：书名、型号、关键词」 | 「搜索二手好物」 | 文案不符，且设计稿明确提示可搜维度 | P1 |
| 15 | 「搜索历史」标题行 | `.sect{margin-top:4px}` + 「搜索历史」13px/500 + **右侧「清空」12px `--sub`** | `.sect-head` + `.sect-title` `32rpx = 16px / 600`，**无「清空」** | 字号 +3px、字重 600；缺清空操作 | P1 |
| 16 | 历史 chips 尺寸 | `.hist .chip{font-size:12px; padding:6px 12px}`，`gap:8px; margin-top:10px` | 全局 `.chip{height:60rpx = 30px; padding:0 26rpx = 13px; font-size:26rpx = 13px}` | 字 +1px、横向 padding +1px、固定高 30px 无纵向 padding | P1 |
| 17 | 「本校热搜」区块 | 标题 13px + 「今天」12px；白卡 `padding:4px 14px`；4 行 `hotrow{font-size:13px; padding:11px 0; gap:10px}`，行间 1px 线，序号 11px 宽 12px，前 2 名主色 500，右侧热度 11px `--hint` | **完全缺失** | 少一个发现入口 | **P0** |
| 18 | 「最近成交」区块 | 标题 13px + 「按校内热度」12px；2 列 grid `gap:8px`，每格 `padding:12px 13px; radius:12px` 白底 13px `--ink` + 副行 11px `--hint`「本校 9 件在售」 | **完全缺失** | 少一个推荐入口 | **P0** |
| 19 | 底部说明 | 11px `--hint` 居中 `margin:22px 0 0`：「输入后会实时提示本校有多少件」 | **完全缺失** | 功能预告缺失 | P2 |
| 20 | 「还没有搜索记录」 | 设计稿无此文案（历史为空时应整块隐藏） | `.form-hint` `22rpx = 11px`「还没有搜索记录」留在原地 | 设计稿没有的文案，且占用纵向空间 | P2 |

---

## 页面：P05 商品详情

**结论**：**明显不一致**（信息卡结构被拆平、举报区块缺失、分享入口重复）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 导航栏 `.nav` | `height:44px`；返回 44×44px（图标 22px）；标题「商品详情」16px/**500**；**右侧分享图标 21×21px** | 原生导航栏（标题 16px）；无右侧分享；另在画廊内叠加**浮动返回圆钮** `68rpx = 34×34px`（`left/top:20rpx = 10px`、白底 90% 不透明、图标 `36rpx = 18px`） | 分享入口从导航栏挪到底部栏，多出一个设计稿没有的浮动钮；浮动钮点击区 34px < 44px（契约要求 ≥44px） | **P0** |
| 2 | 价格信息白卡 `.pblock` | `background:#fff; border-radius:16px; padding:16px`，**价格/标题/stats/tags/担保条都在同一张白卡内** | 直接铺在 `--bg` 底色上（`.detail-body` 无卡片），担保条 `.trust` 单独成块 | 设计稿的核心信息被一张白卡包裹，小程序全部裸露在米色底上，层次丢失 | **P0** |
| 3 | 主价字号 | `font-size:26px`（`--ink`） | `.price-lg = 48rpx = 24px`（`--primary-deep`） | **-2px**、颜色错（G2） | P1 |
| 4 | 「卖家购入价」 | `class="hint" font-size:11px`，**无删除线** | `.strike` `22rpx = 11px` + `text-decoration:line-through` | 多出删除线（设计稿是普通说明文字） | P2 |
| 5 | 标题 `.h2` | 17px / **500**，`margin-top:8px` | `34rpx = 17px` / **600**，`margin-top:16rpx = 8px` | 字重 600（G1） | P1 |
| 6 | stats 行 | `.sub` 12px，`margin-top:8px`：「浏览 86 · 收藏 12 · 2 小时前发布」 | `24rpx = 12px ✓`，`margin-top:14rpx = 7px` | 上间距 -1px | P2 |
| 7 | 标签行 | `.tags{gap:6px; margin-top:10px}`，`.tag` = 20px 高 / radius 999 / 10px | `gap:12rpx = 6px ✓`、`margin-top:20rpx = 10px ✓`，`.tag` = 18px / radius 4px / 500 字重 | 标签形状与高度偏差（G6） | P1 |
| 8 | 担保条 `.trust` | `padding:11px 12px; radius:12px; margin-top:12px; gap:8px`；图标 17px；文案 12px `--primary-deep` | `padding:22rpx(11px) 24rpx(12px) ✓; radius:24rpx = 12px ✓; margin-top:24rpx = 12px ✓; gap:14rpx = 7px`；图标 `34rpx = 17px ✓`；文案 `23rpx = 11.5px` | 基本一致，仅 gap -1px、字 -0.5px | P2 |
| 9 | 卖家卡容器 | `.card{padding:14px}` | `.card-tight{padding:20rpx(10px) 24rpx(12px)}` | 上/下 -4px、左/右 -2px | P1 |
| 10 | 卖家头像 | `.avatar` 44×44px，15px/500 | `.avatar-sm` `64rpx = 32px`，`26rpx = 13px` | **-12px**，头像明显偏小 | P1 |
| 11 | 卖家名 | `font-size:14px; font-weight:500` | `28rpx = 14px / 600` | 字重 600 | P1 |
| 12 | 卖家副信息 | 11px `--hint`：「计算机学院 · 已成交 6 笔 · 28 号楼」 | `22rpx = 11px`：`{{schoolName}} · 已成交 N 笔` | 缺「学院」与「楼栋」，且不可点进卖家主页 | P1 |
| 13 | 卖家行右侧箭头 | `.chev` 16×16px（可点击进卖家主页） | **完全缺失** | 缺失跳转暗示 | P1 |
| 14 | 描述卡内边距 | `.card{padding:16px}` | `.card{padding:28rpx = 14px}` | -2px | P2 |
| 15 | 「商品描述」标题 | `.h3` 15px/500，`margin-bottom:10px` | `30rpx = 15px / 600`，`margin-bottom:16rpx = 8px` | 字重 600、下间距 -2px | P1 |
| 16 | 描述正文 | `.desc` 14px / 1.75 | `27rpx = 13.5px / 1.75` | -0.5px | P2 |
| 17 | 描述下 kv 行 | `.kv` 13px `--sub`（label）+ `b` 13px `--ink`/400，`padding:7px 0` | `.kv-k` `24rpx = 12px / --hint`、`.kv-v` `26rpx = 13px / --ink`、`padding:14rpx = 7px 0 ✓` | label 字 -1px 且色号降级（`--sub` → `--hint`） | P2 |
| 18 | 第 3 行 kv 文案 | 「发布者 / 北京大学 · **学生自选学校**」 | 「发布者 / {{school.name}} · **学生自选**」 | 文案截断 | P2 |
| 19 | 举报卡片 | 白卡 `padding:14px`，两端对齐：「商品信息不实、疑似违禁品？」11px `--hint` + 「举报该商品 ›」11px `--primary-deep` | **完全缺失** | 合规/风控入口缺失 | **P0** |
| 20 | 相似闲置标题行 | `.sect`「相似闲置」15px/500 + 右侧「更多 ›」12px `--sub` | `.sect-bar` + `.sect-title` `32rpx = 16px / 600`，**无「更多 ›」** | 字号 +1px、字重 600；缺「更多」出口 | P1 |
| 21 | 相似卡尺寸 | `.sim{width:118px}`、`.sim .thumb{height:96px}`、`p` 12px/1.4 高 34px `margin:7px 0 2px`、`.price` 14px | `236rpx = 118px ✓`、`192rpx = 96px ✓`、`24rpx = 12px` 高 `68rpx = 34px` `margin-top:14rpx = 7px ✓`、`.price-sm = 14px` ✓（色 `--primary-deep`） | 尺寸全对；仅金额色错（G2） | P1（色） |
| 22 | 底部操作栏 · 收藏 | `.favbtn` `52×48px`、`font-size:10px`、图标 21px、`gap:2px` | `.favbtn` `width:104rpx = 52px`、**无 height**（内容实测 ≈39px）、`font-size:19rpx = 9.5px`、图标 `42rpx = 21px ✓` | 高度 -9px、字号 9.5 vs 10px | P1 |
| 23 | 底部操作栏 · 分享按钮（多出） | 设计稿底部只有「收藏 + 立即购买」，分享在导航栏右侧 | 中间插入 `.share-btn`（`88rpx = 44px` 宽 ghost 按钮 + 18px 图标） | 分享入口重复（导航栏已无，这里独占一个按钮），挤压「立即购买」 | P1 |
| 24 | 主按钮高度 | `48px` | `88rpx = 44px` | -4px（G3） | P1 |
| 25 | 底部占位高度 | 设计稿 `.actionbar` 参与 flex 布局（不浮动，无需占位） | `.actionbar` 在 `app.wxss` 里是 `position:fixed`，页面另加 `.actionbar-holder{height:140rpx = 70px}` | 实际栏高 ≈ `10+44+10+safe = 64px`，占位多 ≈6px（底部白边偏大） | P2 |
| 26 | 「AI 价格参考」区块（多出） | 设计稿无此区块 | `.price-ref`（`--soft-2` 底、`padding:20rpx 24rpx`、`25rpx/500 --primary-deep`） | 设计稿没有的区块（产品迭代项，需设计确认） | P2 |

---

## 页面：P06 确认订单

**结论**：**明显不一致**（缺「支付方式」「安全提示」两个区块，交付方式结构被改写，区块顺序错）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 区块顺序 | 商品摘要 → **交付方式** → 联系与约见 → 金额明细 → **支付方式** → **安全提示** | 商品摘要 → **联系与约见** → **交付方式** → 金额明细 | 交付方式与联系顺序颠倒；支付方式、安全提示整块缺失 | **P0** |
| 2 | 支付方式区块 | `.payrow{display:flex; gap:10px; padding:14px}` 白卡：微信图标 `26×26px radius:7px #07C160` + 「微信支付」14px + 「零钱、银行卡均可」11px + 右侧 radio `20×20px` 主色实底 + 7px 白点 | **完全缺失** | 下单前无法确认支付渠道 | **P0** |
| 3 | 安全提示 `.notice` | 白卡 `padding:12px; radius:12px; margin-top:12px`，11px/1.6 `--hint`：「平台不会以任何理由要求你转账到私人账户。货款由平台保管…」 | **完全缺失** | 交易安全告知缺失 | **P0** |
| 4 | 交付方式呈现 | 单选卡片：白卡 `padding:14px`、`gap:10px`；`radio 20×20px`（`inset 0 0 0 1.5px --line-strong`，选中主色实底 + 7px 白点）；标题「校内当面交付」14px；说明 11px `--hint`「和卖家约时间地点，当面验货后再确认收货」；右侧 `tag-primary`「本期唯一方式」 | `.chips` 两个可切换 chip：「面交」「校内代送」（选中 `chip-on` 主色实底） | 设计稿是**唯一方式的单选卡**，小程序变成两选一；radio、说明文案、「本期唯一方式」标签全缺 | **P0** |
| 5 | 底部操作栏左侧「实付」 | `flex:1` 区块：`hint`「实付」+ `.price{font-size:20px}`，与右侧 `min-width:140px` 的「提交订单」并排 | 只有一个全宽按钮「提交并支付 ¥xxx」 | **缺「实付 + 金额」信息区**，且按钮文案不符 | **P0** |
| 6 | 约见地点字段 | 独立字段：`flabel`「约见地点 *」，`input` 占位「校内具体位置」 | 只在「面交」模式下出现一个无 label 的 `input`（占位「面交地点，例：图书馆东门」），嵌在交付方式卡内 | 位置错（应在联系卡内）、缺必填 label | P1 |
| 7 | 「给卖家留言」字段 | `flabel`「给卖家留言」+ 右侧 `hint`「选填」+ `input` 占位「比如：晚上 7 点方便吗」15px | **完全缺失** | 少一个字段 | P1 |
| 8 | 手机号字段提示位置 | placeholder「仅本次交易的对方可见」 | `.fl-hint` 放在 label 右侧（「仅本次交易的对方可见」），placeholder 改「用于面交联系」 | 与设计稿不一致，且 label 行右侧多出文字挤压 | P2 |
| 9 | 表单卡字段间距 | `.field{padding:14px 0}`，卡 `padding:0 14px` | `.field{padding:24rpx = 12px 0}`，`.formcard{padding:2rpx 28rpx}` | 上下各 -2px（G15） | P1 |
| 10 | 字段 label | 13px / 400 `--sub` | `24rpx = 12px / 500` | -1px + 字重 500 | P1 |
| 11 | 输入框字号 | 16px（契约 §3 硬规则，防 iOS 聚焦缩放） | `30rpx = 15px` | **违反硬规则**，iOS 上聚焦会整页放大 | P1 |
| 12 | 金额明细卡内边距 | `padding:8px 14px 14px` | `.card{padding:28rpx = 14px}` | 上 -6px | P2 |
| 13 | 「你需支付」文案 | 「你需支付」 | 「需付」 | 文案不符 | P1 |
| 14 | 服务费行 | `平台服务费` + `¥0.00` + 副文案「由卖家承担」（`hint` 小字） | 合并为「平台服务费（由卖家承担）」+「¥0.00」 | 主/副信息层级丢失 | P2 |
| 15 | 金额格式 | `¥1,980.00`（两位小数 + 千分位） | `¥{{p.priceText}}`（无小数） | 金额精度展示不一致（订单类页面应统一两位小数） | P1 |
| 16 | 商品摘要缩略图 | `76×76px` | `160rpx = 80px`，`radius:24rpx = 12px` | +4px | P2 |
| 17 | 商品摘要 · 数量 | 价格与「x1」同一行两端对齐 | **无 x1** | 缺数量信息 | P1 |
| 18 | 商品摘要 · 副信息 | 11px：「9 成新 · 北京大学 · 28 号楼」 | 「`schoolName` · `sellerName`」 | 内容不符（缺成色与楼栋） | P2 |
| 19 | 商品摘要标题 | 13px / 1.5 | `28rpx = 14px / 1.45` | +1px | P2 |
| 20 | 首卡上边距 | `content` 无上 padding，摘要卡紧贴导航 | 摘要卡为 `.card.sect`，`.sect{margin-top:40rpx = 20px}` | 首屏顶部多出 20px 空白 | P2 |
| 21 | 提交态按钮 | p24 §4：按钮置灰 + 14px 转圈 + 文案「正在提交订单…」，期间禁用点击 | `bindtap="{{submitting ? '' : 'submit'}}"`（动态事件名，WXML 不支持，空字符串会导致事件绑定时报错/不可恢复）+ 无转圈 | 提交中状态不符合 p24；且动态 `bindtap` 写法本身不可靠 | P2 |

---

## 页面：P07 支付结果（成功 / 未完成）

**结论**：**明显不一致**（整页退化为「emoji + 一行文案 + 两个按钮」，成功态缺 4 个区块、失败态缺 4 个区块）

### 成功态（P07）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 顶部结果徽章 `.badge` | `64×64px` 圆、底 `--success-soft`、内含 30×30px 对勾（`stroke-width:2.2` `--success`）、`margin:0 auto 16px`；整体 `.result{padding:34px 0 8px}` | `<view class="icon">✅</view>`，`font-size:120rpx = 60px` emoji，无圆底 | 无 64px 圆底 + 线性对勾；emoji 跨机型样式不可控（G11） | **P0** |
| 2 | 「支付成功」标题 | `.h1` 22px / 500 | `.main` `36rpx = 18px / 500` | **-4px** | P1 |
| 3 | 金额 `.amount` | 独立一行：`30px / 500 / -0.6px / tabular-nums / --ink`，`margin:10px 0 4px` | 与订单号合并进副文案：`¥{{order.totalText}} · {{orderNo}}`，`26rpx = 13px / --hint` | **30px → 13px（-17px）**，金额从主角降为附注 | **P0** |
| 4 | 副文案 | 12px `--sub`：「已通知卖家，请按约定时间当面交付」 | 无（原位置被金额 + 订单号占用） | 缺关键指引 | P1 |
| 5 | 订单信息卡 | 白卡 `padding:8px 14px`、`margin-top:20px`，4 行 `.kv` 13px：商品 / 订单号（12px `num`）/ 支付方式 / 卖家 | **完全缺失** | 缺订单凭证信息 | **P0** |
| 6 | 「接下来」步骤卡 | `.sect`「接下来」15px + `.steps` 白卡 `padding:4px 14px 14px`，3 步：序号 `19×19px` 圆（`--soft` 底 / `--primary-deep` 11px）、标题 13px、说明 11px `--hint`、步间 1px 竖线 12px | **完全缺失** | 缺「约时间 → 当面验货 → 确认收货」的流程引导（直接影响收货确认率） | **P0** |
| 7 | 「开启提醒」条 | `.wantedbar`（底改 `--soft-2`）`margin-top:16px`：「开启提醒」13px `--primary-deep` + 说明 11px `--sub` + 右侧 `tag-primary`「已开启」 | **完全缺失** | 缺提醒开关状态 | **P0** |
| 8 | 底部按钮布局 | 横排：`ghost`「返回首页」+ 主色「查看订单」，`gap:10px`、`margin-top:24px` | 竖排：`btn block`「查看订单」+ `ghost block`「回首页」，`margin-top:80rpx = 40px` | 布局由横排改竖排、**左右顺序颠倒**、上间距 40 vs 24px | P1 |
| 9 | 底部客服提示 | 11px `--hint` 居中 `margin-top:18px`：「有疑问？点右上角「我的 - 设置 - 联系客服」」 | **完全缺失** | 缺售后路径 | P1 |
| 10 | 页面顶部间距 | `.result{padding:34px 0 8px}` | `style="padding-top:120rpx = 60px"` | +26px（内容整体下坠） | P1 |

### 未完成态（P07b）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 11 | 徽章 | `64×64px` 圆、底 `--warn-soft`、内含 28×28px 感叹号（`--warn`） | `😕` emoji（60px 字号），无圆底 | 无圆底、无 `--warn` 语义色 | **P0** |
| 12 | 标题 | `.h1`「支付未完成」22px/500 | `.main` `36rpx = 18px / 500` | -4px | P1 |
| 13 | 倒计时 pill `.countdown` | `inline-flex; gap:6px; background:--warn-soft; color:--warn; radius:999px; padding:7px 14px; font-size:12px; margin-top:14px; tabular-nums` + 14px 时钟图标 +「剩余 28 分 41 秒自动关闭」 | 只有一行纯文本塞进 `.sub`：「订单已保留，剩余 X」`26rpx = 13px / --hint` | **无 warn 色 pill、无图标、无 tabular-nums**，紧急感完全丢失 | **P0** |
| 14 | 商品摘要卡 | 白卡 `padding:14px; gap:12px; margin-top:20px`：缩略图 `64×64px` + 标题 13px clamp2 + 「订单 CM… · 黄同学」11px `--hint` + 金额 16px | **完全缺失** | 用户不知道是哪一单 | **P0** |
| 15 | 「可能的原因」卡 | 白卡 `padding:14px; margin-top:24px`：`.h3` 15px + 3 条原因 12px/1.75 `--sub` + 1px 分隔线 + 11px `--hint` 兜底说明 | **完全缺失** | 缺自诊断信息 | **P0** |
| 16 | 按钮布局与文案 | 横排：`ghost`「查看订单」+ 主色「重新支付」 | 竖排：主色「继续支付」+ `ghost`「查看订单」 | 「重新支付」→「继续支付」文案不符；横排变竖排、顺序颠倒 | P1 |
| 17 | 处理中态（设计稿无） | — | `⏳` + 「正在确认支付结果…」18px | emoji（G11）；设计稿无此态（可接受，但应改为线性图标 + 骨架） | P2 |

---

## 页面：P08 我的订单

**结论**：**明显不一致**（订单卡缺底部操作行 → 列表变成只读；倒计时与多行提示缺失）

| # | 位置（元素/选择器） | 设计稿规格 | 小程序实现 | 差异说明 | 级别 |
|---|---|---|---|---|---|
| 1 | 订单卡底部操作行 `.ord-foot` | `padding-top:12px; margin-top:12px; 1px 上边框`，两端对齐：左侧金额 16px，右侧操作按钮组（`height:32px; padding:0 12px; font-size:12px; radius:9px`）：「取消订单 + 去支付」/「联系卖家 + 查看详情」/「确认收货」/「退款详情」/「找同款 + 查看详情」 | **整行缺失**：无分隔线、无金额、**无任何操作按钮**（`onTap` 只有整卡跳详情） | 卡片全靠跳详情二级页，**列表层最核心的状态操作全部消失** | **P0** |
| 2 | 金额位置 | 金额在卡**底部左侧**（`--ink` 16px） | `.oprice` 在卡**中部右侧**（`32rpx = 16px / 500`，色 `--primary-deep`） | 位置与语义不符（价格与操作应在同一底栏对齐） | **P0** |
| 3 | 倒计时提示 `.tip` | `display:flex; gap:6px; margin-top:8px; font-size:11px; color:--warn; tabular-nums` + 13px 时钟图标「剩余 28 分 41 秒，超时自动关闭」（待确认态为 `--sub`「剩 2 天 23 小时自动确认收货」） | **完全缺失** | 待付款/待确认的时限信息全无，用户不知道会被自动关单 | **P0** |
| 4 | 买卖切换 `.seg` | 底 `#F6F1EE`、`padding:4px`、`gap:6px`、`radius:12px`；`.on` = **白底 + `--ink` + 500** | 底 `--card`（白）、`padding:6rpx`；`.item.on` = **主色实底 + 白字** | **选中态样式反了**，且外层缺灰底，视觉上变成「一个主色按钮 + 一个白按钮」 | **P0** |
| 5 | 状态筛选文案 | 「全部 / 待付款 / 待交付 / 待确认 / 已完成 / 退款」（6 项） | 「全部 / **待支付** / 待交付 / 待确认 / 已完成 / **退款中** / **已退款**」（7 项） | 「待付款」→「待支付」文案不符；「退款」被拆成 2 项 | P1 |
| 6 | 状态行副文案（第二/三行） | 11px `--hint`，多行：「孙同学 · 三教自提」/「卖家 24 小时内未交付，可申请退款」/「已上传交付凭证」/「预计 1–3 个工作日到账」 | `.ometa` 仅 1 行 `{{item.timeText}}` | 缺卖家、地点、状态说明 | P1 |
| 7 | 订单卡内边距 | `padding:12px 14px` | `padding:26rpx = 13px` | 上/下 +1px、左/右 -1px | P2 |
| 8 | 缩略图 | `72×72px` | `120rpx = 60px` | **-12px** | P1 |
| 9 | 标题字号 | 13px / 1.5 | `28rpx = 14px / 1.45` | +1px | P2 |
| 10 | 订单号 | 11px `--hint` `tabular-nums` | `22rpx = 11px ✓` `tabular-nums ✓` | 一致 | — |
| 11 | 状态标签 | `.tag` 20px 高 / radius 999 / 10px | `.tag` 18px / radius 4px / 10px | 形状与高度（G6） | P1 |
| 12 | 筛选 chips 通栏 | `.chips{margin:0 -16px; padding:4px 16px 2px}`（可左右满幅滚动） | `.chips-scroll` 在 `.page` 的 `32rpx` 内边距里，**无负 margin** | 左右各内缩 16px，滚动时右侧被裁切在 16px 处，看不出还有更多项 | P1 |
| 13 | 筛选 chips 上间距 | `padding-top:4px` | `.chips-scroll{margin-top:16rpx = 8px}` | +4px | P2 |
| 14 | 列表起始间距 | `.mt12` = 12px | 首个 `.ocard{margin-top:20rpx = 10px}` | -2px | P2 |
| 15 | 卡片圆角 / 阴影 | `border-radius:16px`，无阴影 | `32rpx = 16px ✓`，`box-shadow:var(--shadow-card)` | 多出阴影（G12） | P2 |
| 16 | 底部文案 | 11px `--hint` 居中 `margin:6px 0 0`：「没有更多订单了」 | `24rpx = 12px`「— 没有更多了 —」，`padding:24rpx` | 文案加破折号、字 +1px | P2 |
| 17 | 空态 | p24 §1：线性图标 48px + 「还没有买过东西」14px `--ink` + 副文案 12px + 主色「去逛逛」38px | `🧾` emoji + 「还没有买入记录」14px `--sub` + 「去逛逛，说不定有需要的」+ `btn ghost-green sm`（34px，绿色 soft 底） | emoji（G11）；文案不符（「还没有买过东西」/「去逛逛」）；按钮样式与尺寸不符（应用主色或 ghost，38px） | P1 |
| 18 | 我的订单页无「待付款」提示时的即时操作 | 待付款卡提供「取消订单 / 去支付」 | 无 | 同 #1 | **P0** |

---

## 设计稿未覆盖的新增/差异区块

> 口径：这些区块**不计入 P0/P1/P2 统计**（上文表格中以 P2 记录的条目在此汇总，供产品/设计侧决策）。
> 决策待定：**需产品决策：补设计稿 or 移除**。

| 页面 | 区块 | 小程序实现 | 设计稿 | 需产品决策 |
|---|---|---|---|---|
| P01 选择学校 | 「热门学校」chips 区 | `.hot-grid` + `.hot-item`（`--soft` 底 / `--primary-deep` 字 / `padding:16rpx=8px 30rpx=15px` / radius 999 / `26rpx=13px`） | 无（设计稿只有定位卡 + 省份列表 + 查看全部） | 补设计稿（明确位置/顺序/是否替代省份列表首屏） or 移除 |
| P02 首页 | 商品卡收藏角标 | `.pthumb-fav` 白底圆 `44rpx=22px` + 主色心形 `26rpx=13px` | 无（商品卡只有成色角标 `.cond`） | 补设计稿（角标间距/与成色角标冲突时的避让规则） or 移除 |
| P02 首页 | 排序下拉浮层 | `.sort-mask`（`z-index:700`）+ `.sort-pop`（`absolute; right:32rpx; width:280rpx=140px`，含勾选态） | 只有「最新发布 ▾」文字 + 折线箭头，无浮层稿 | 补设计稿（浮层锚点/宽度/遮罩） |
| P05 商品详情 | 「AI 价格参考」条 | `.price-ref`（`--soft-2` 底 / `padding:20rpx=10px 24rpx=12px` / 标题 `25rpx=12.5px/500 --primary-deep` / 说明 `22rpx=11px --sub`） | 无 | 补设计稿 or 移除（若保留，标题色违反了 G2 的「金额用 ink」口径） |
| P05 商品详情 | 「暂不可购买」提示条 | `.blocked`（`--warn-soft` 底 / `22rpx=11px` padding / `--warn` 字 `24rpx=12px`）+ 底栏 `btn-disabled`「暂不可购买」 | 无（设计稿始终是「立即购买」） | 补设计稿（下架/已售罄态的整页规格） or 保留但补设计 |

---

## 非视觉代码缺陷（顺带发现）

> 前缀 `[非视觉]`：审查过程中顺带发现的实现层缺陷，与视觉一致性无关，供后续单独修复。

| # | 位置 | 缺陷 | 影响 | 级别 |
|---|---|---|---|---|
| N1 | `pages/order-confirm/index.wxml:51` | `[非视觉]` `bindtap="{{submitting ? '' : 'submit'}}"` —— WXML 不支持动态事件名绑定，空字符串会绑成无效 handler | 提交中/失败后按钮可能彻底失联，无法重试 | P2（功能） |
| N2 | `pages/order-confirm/index.wxml:51` | `[非视觉]` 「提交中」只用 `disabled` 类改底色，**无 `pointer-events` 外的逻辑防重复提交**（`--` 类未禁用点击），也无 p24 §4 的 14px 转圈 | 弱网下可重复提交，产生重复订单 | P2（功能） |
| N3 | `pages/category/index.wxss:4-9` | `[非视觉]` `.cat-page{height:100vh}` 与 `.page{padding:0 32rpx 40rpx}` 叠加且无 `box-sizing` 重置 | 页面总高 = 100vh + 20px，底部内容被裁 20px（视觉侧见 G23） | P1 |

---

## 附：本批次 P0 汇总（按修复优先级）


| 优先级 | 页面 | P0 数 | 问题摘要 |
|---|---|---|---|
| 1 | P07 支付结果 | 9 | 徽章 emoji、金额降级为 13px、成功态缺订单卡/步骤卡/提醒条、失败态缺倒计时 pill/摘要卡/原因卡 |
| 2 | P04 搜索 | 7 | 缺页内返回+取消、缺「本校 N 件」、缩略图 95 vs 66px、条目文案顺序错、缺 CTA 卡、未输入态缺热搜/最近成交 |
| 3 | P01 选择学校 | 5 | 缺页头引导、定位卡、在售数量副文案、查看全部、底部协议条 |
| 4 | P06 确认订单 | 5 | 缺支付方式、缺安全提示、交付方式被改成 chips、底部缺「实付」 |
| 5 | P08 我的订单 | 5 | 订单卡缺底部操作行、金额位置错、缺倒计时、seg 选中态反色 |
| 6 | P02 首页 | 4 | 「本校在售」缺数量、「全部」未高亮、卡 meta 缺卖家·地点、价格错色 |
| 7 | P03 分类 | 3 | 顶栏搜索整块缺失、二级筛选缺失、左栏内缩 16px |
| 8 | P05 商品详情 | 3 | 价格信息缺白卡、举报卡缺失、分享入口重复 + 导航栏分享缺失 |
| — | 全局 | 3 | `.price` 错色错字重、`.seg` 选中态反色、tabBar 发布按钮用 `--primary-bright` |
