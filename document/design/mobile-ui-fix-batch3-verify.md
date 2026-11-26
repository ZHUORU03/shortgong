# 第三批修复复核

> 复核人：QA（只读，未改任何源码）
> 复核对象：`pages/school-select/`、`pages/home/`、`pages/category/`、`pages/search/`（12 个文件）
> 基准：`mobile-ui-fix-batch3.md` + `mobile-ui-audit-batchA.md` P01–P04 四张表 + `design/p01..p04b*.html`
> 方法：逐文件读源码 + 逐条读 `server/` 后端契约 + `git diff` / mtime 定范围 + 脚本查死绑定

---

## 结论

**有条件可交付。** 四页的主要视觉与结构项均落地（P03/P04 基本零偏差），但存在 **3 项必须先修**，其中 1 项是本批新引入的功能性回归。

| 统计 | 数值 |
|---|---|
| 落地核查项 | P01 10 项 / P02 14 项 / P03 14 项 / P04 18 项 |
| 已落地 | 52 项 |
| 未落地或偏差 | 6 项（P1×3、P2×3） |
| 缺数据判断 | 6 条中 **4 条成立、1 条措辞不准（数据有、接口未下发）、1 条部分不成立（可降级）** |
| 回归 | 范围零越界、三份禁改文件零改动、自检全过 |
| 路由结论 | **退回工程师修 3 项 P1，P2 可延后** |

---

## 一、缺数据判断核实（6 条逐条）

### 1. P01 定位推测卡 —— ✅ **缺数据成立**

| 证据 | 结论 |
|---|---|
| `SchoolVO.Item(Integer id, String name, String shortName, String city, boolean isHot)` | 无经纬度 |
| `ct_school` 建表（`V1__baseline.sql`）：`id/name/short_name/province/city/pinyin/sort/is_hot/status/create_time/update_time` | **表里根本没有 lat/lng 列** |
| `SchoolController` 只有 `GET /schools`、`GET /schools/{id}` | 无 nearby / 无 distance |

不是偷懒：坐标在库里不存在，`wx.getLocation` 拿到 lat/lng 后无处匹配，且小程序端无逆地理编码能力（需后端）。**整块不渲染是正确取舍**，但存在可用现有数据做的替代降级（见第五节）。

---

### 2. P01 分组头省份名 —— ⚠️ **「分组不是省份」成立，但「缺数据」措辞不准**

| 证据 | 结论 |
|---|---|
| `SchoolService.list()` 用 `letterOf(school)` 按 `pinyin` 首字大写分组：`SchoolVO.Group(String letter, List<Item> schools)` | 分组键确实是字母，不是省份 |
| `SchoolVO.Item` 无 `province` 字段 | 前端拿不到省份 |
| **但** `ct_school.province VARCHAR(32) NOT NULL` 存在，且 `GET /schools?province=` 已是现成参数、`SchoolVO.Detail` 已在返回 `province` | **数据有，只是列表 DTO 没下发** |

判定：前端显示「A · 共 N 所」是当下唯一诚实的做法（N = `item.schools.length`，真实）。但这不是「后端没数据」，是「列表接口少给一个字段」——`Item.from()` 加 `province` 约 2 行。要不要改成省份分组是产品决策，不是数据可用性问题。

---

### 3. P01 学校行副行「在售 128 件 · 1,204 位同学」 —— ✅ **缺数据成立**

| 证据 | 结论 |
|---|---|
| `Item` 无 `onSaleCount` / `studentCount` | 列表不返回 |
| `Detail.onSaleCount` 存在，但需逐校 `GET /schools/{id}` → 1365 所 = 1365 次请求（`countOnSale` 是 COUNT(*)） | 不可行 |
| `ct_user` 无「同学数」统计口径（只有 `ct_user.school_id`，无任何聚合表） | 「1,204 位同学」确实做不到 |

显示 `city` 是合理的真实降级。补 `Item.onSaleCount` 需要一条 `GROUP BY school_id` 聚合，成本中等，建议后置。

---

### 4. P03 二级筛选 chips —— ✅ **缺数据成立**

| 证据 | 结论 |
|---|---|
| `CategoryVO.Item(Integer id, String name, String icon, int onSaleCount)` | 无 `children` |
| `Category` 实体有 `parentId`，注释写「本期只做一级，`parentId` 保留给未来二级」 | 只有预留列，无数据 |
| `V1__baseline.sql` 种子：10 行 `ct_category`，`parent_id` **全为 0** | 无任何子分类行 |
| 设计稿示例「考研/外语/计算机/公考」中，只有「考研」是一级分类，「外语/计算机/公考」连一级都不存在 | 无法用现有数据拼 |

用一级分类冒充会与左栏完全重复，整块不渲染是对的。

---

### 5. P04 本校热搜 / 最近成交 —— 🔶 **热搜缺数据成立；最近成交「语义不同」的理由不成立**

| 项 | 证据 | 结论 |
|---|---|---|
| 热搜 | 遍历全部 `@GetMapping`（18 个 Controller），**无** `hot-keywords` / `trending` / `hotSearch`；`/configs/public` 的 `PublicConfigVO` 10 个字段里也没有热搜位 | **成立** |
| 最近成交 | 同上无成交榜接口；`/products` 的 `feed()` 参数只有 `categoryId/sort/priceMin/priceMax/condLevels/cursor/limit/guestSchoolId`，**没有 status 参数**，`ProductService.feed` 只服务在售 | 「不能拿在售顶替成交」这句本身对 |
| **但** | 设计稿 `p04b-search-idle.html` 的「最近成交」卡片内容是 `<span>高数 同济第七版<em>本校 9 件在售</em></span>` —— **副行文案本身就是在售件数，不是成交数据** | **这条判断不成立** |

所以最近成交可以用 `GET /categories` 的 `CategoryVO.Item.onSaleCount`（真实，且已按 token 的 `schoolId` 统计）1:1 还原：2 列 grid，主文案分类名，副文案「本校 N 件在售」。工程师用「语义不同」整块砍掉，属于**过度保守，不是缺数据**。

---

### 6. P02/P03/P04 商品卡 meta 的卖家与地点 —— ⚠️ **数据存在，只是 `ListItem` 没 join**

| 证据 | 结论 |
|---|---|
| `ProductVO.ListItem` = `id/title/price/origPrice/cover/condLevel/condText/schoolId/isFavorite/rankTime/createTime` | 确实无 `sellerName`、无 `meetPlace` |
| **但** `ct_product.meet_place VARCHAR(64)` **列存在**（约见/自提地点） | 地点数据有 |
| **但** `ct_user.nickname` 存在，且 `ProductVO.SellerBrief(nickname)` 在详情页已在用 | 卖家数据有 |

结论：**不是「缺数据」，是「列表接口没 join」**。README 式说法应改为「接口未下发」，否则容易让后端以为要新造数据。

**关于「容错拼接是否真能自动生效」——已逐字核实，成立：**

| 文件 | 行 | 写法 |
|---|---|---|
| `pages/home/index.js` | 103 | `[p.sellerName \|\| p.sellerNickname, p.meetPlace \|\| p.place, timeText].filter(Boolean).join(' · ')` |
| `pages/category/index.js` | 56 | 同上（逐字一致） |
| `pages/search/index.js` | 72 | 同上（逐字一致） |

三页均非硬编码「只显示时间」：`filter(Boolean)` 会剔掉 `undefined` 和 `''`（`meet_place` 默认值正是空串，会被正确剔除）。**后端只要把字段名取 `sellerName` / `meetPlace` 放进 `ListItem`，三页零改动自动变成「李同学 · 28 楼 · 2 小时前」。** 同时代码还兜了 `sellerNickname` / `place` 两个别名，容错度足够。

---

## 二、区块落地（只列未落地 / 仍有偏差）

### P01 选择学校

已落地且核对无误：页头引导（`.wrap-h` 16rpx 顶 / `h1` 48rpx·500 / `p` 24rpx `--sub`）、分组头「共 N 所」、学校行（`.ini` 68rpx radius 20rpx、主名 28rpx **400**、chev 已换成 `icon-right` 图标）、「查看全部学校 ›」+ `showAll`、客服兜底文案、搜索胶囊、骨架、空态改线性图标。

**底部协议条（合规重点）—— 逐项实测通过：**

| 检查点 | 结果 |
|---|---|
| 是否真能勾选 | ✅ `bindtap="onToggleAgree"` 切 `agreed`，`.cb.on` 主色实底 + `icon-check` |
| 状态是否入 data | ✅ `data.agreed`，并 `wx.setStorageSync('mk_school_agree')` 本地留存 |
| 未勾选点学校行是否被拦 | ✅ `onPick()` 首行 `if (!this.data.agreed) { showToast('请先阅读并同意用户协议'); return }` —— 真的阻断，**不是画了个勾选框** |
| 协议名是否可跳 | ✅ `catchtap="goAgreement"` → `/pages/agreement/index`，该页已在 `app.json:25` 注册且内容完整 |
| 遮挡处理 | ✅ `.sch-page` 预留 200rpx + safe-area |

**未落地 / 偏差：**

| # | 项 | 问题 | 级别 |
|---|---|---|---|
| 1 | **1365 所全量渲染** | `V5__school_full_list.sql` 把学校补到 **1365 所**；`SchoolMapper.selectAllActive()` 无 limit，`/schools` 一次返回全量分组；`COLLAPSED_GROUPS = 6` → 首屏 **235 行**（A29+B59+C82+D41+E1+F23），点「查看全部」一次 setData **1365 行**（≈300KB payload、约 8000 个节点）。设计稿是按「省份 · 共 12 所」写的，本批按 22 所时代的思路设了折叠阈值 | **P1**（首屏卡顿风险） |
| 2 | 协议文案缺《隐私政策》 | 设计稿：`我已阅读并同意《用户协议》与《隐私政策》…`；实现只链《校园集市用户协议》。`PublicConfigVO.privacyUrl` 是现成字段 | **P1**（合规） |
| 3 | 勾选框点击区 | `.cb` 36rpx = 18px，低于契约 44px 最小点击区（设计稿也是 18px，属设计稿自身问题，但可顺手用 padding 扩热区） | P2 |
| 4 | 骨架行高 | `.sk-row` 134rpx(67px) vs 真实行 120rpx(60px)（13px×2 + 34px），加载完会跳 7px/行，违反 p24 §2 | P2 |
| 5 | `hasActiveOrder` 死字段 | `data.hasActiveOrder` 从不置 `true` → FR-105「有进行中订单」弹窗**永不触发**，`onPick` 里那段是死代码 | P2 |
| 6 | 定位卡 | 整块不渲染（判断成立，见第一节） | 已知缺口 |

### P02 首页

已落地且核对无误：「本校在售 N」、默认「全部」选中态、卡片金额 16px/`--ink`、铃铛 88rpx(44px) + 红点 9px/6px/1.5px 白环、`.school-btn` 88rpx、`.home-head`、分类行负边距、求购条、卡片圆角 32rpx、成色角标、排序文字、列表尾文案。

| # | 项 | 核查结果 | 级别 |
|---|---|---|---|
| 1 | 「本校在售 N」数据源 | ✅ 用 `GET /schools/{id}` 的 `onSaleCount`（`SchoolVO.Detail.onSaleCount`，`countOnSale` COUNT(*) 真实） | — |
| 2 | 拿不到时是否真的不显示 0 | ✅ `countText: n > 0 ? '本校在售 ' + n : '本校在售'`，`catch` 也回落 `'本校在售'`，**任何分支都不会出现「0」** | — |
| 3 | **错误态「重新加载」按钮失效** | ❌ `bindtap="refresh"` → `refresh(e)`，`e` 被当成 `silent`（truthy）→ `if (!silent)` 不执行 → `error` 永不置 `false`。即使请求成功，wxml 仍走 `wx:elif="{{error}}"` 停在错误态。**本批加 `silent` 参数引入的回归**（原 `refresh()` 无参，事件对象被忽略）。可下拉刷新恢复（`onPullDownRefresh` 调 `refresh()` 无参） | **P1** |

### P03 分类

**14 项全部落地，无偏差**，重点项逐条确认：

| 检查点 | 结果 |
|---|---|
| 左栏是否真贴边 | ✅ `.cat-page{padding-left:0;padding-right:0;padding-bottom:0}` 覆盖 `.page` 的 `0 32rpx 40rpx`，`.cats` 从 x=0 起 |
| 补的顶部返回 + 搜索行 | ✅ `.topbar` 4rpx 32rpx 20rpx；`.back` 88rpx（图标 44rpx，`margin-left:-20rpx`）；`.searchpill` 76rpx/28rpx/`--soft-2` |
| **左栏底色 / 选中态是否掰回来** | ✅ **已掰回来**：`.cats{background:#fff}` + `.cat-item.on{background:var(--bg);color:var(--ink);font-weight:500}` —— 正是设计稿的「白栏 + 米色选中行」（之前是米栏 + 白行） |
| 竖条 3px / 20px 高 | ✅ `width:6rpx`(3px)、`top/bottom:30rpx`(各 15px)，行高 100rpx(50px) → 竖条 20px |
| 排序行下划短线 | ✅ 已删（wxss 中无 `::after` 装饰线），选中改 `--primary-deep` + 500 |
| 缩略图 76px | ✅ `.itemthumb` 152rpx |

遗留（**非本批引入**）：

| # | 项 | 问题 | 级别 |
|---|---|---|---|
| 1 | 分页永不触发 | `.cat-page{height:100vh}` + `.pane{overflow-y:auto}` → 滚动容器是 `.pane` 而非页面，页面级 `onReachBottom` **永远不触发**，分类页只能看到第一页 | P2（遗留） |
| 2 | 成色角标多出 | `.itemthumb-cond` 设计稿没有（audit #14 已报过） | P2 |

### P04 搜索

**18 项全部落地，无偏差**，重点项逐条确认：

| 检查点 | 结果 |
|---|---|
| 缩略图 66px | ✅ `.res-cover` 132rpx |
| 文本顺序 标题→meta→金额 | ✅ wxml 顺序 `res-title` → `res-meta` → `res-price`（改对了，原来金额在 meta 之上） |
| 一张白卡包多条 + 首末圆角 + 1px 分隔 | ✅ `.rescard` 白卡 radius 32rpx + `overflow:hidden`（首末圆角由容器裁切）；`.res + .res::before` 1px `--line`，`left:28rpx` 与内距对齐 |
| CTA 卡 | ✅ 有，且只在有结果时出现，文案带 `{{kw}}` |
| 页内返回 + 「取消」 | ✅ `.back` + `.cancel` 均 `bindtap="goBack"` |
| 「本校 N 件」用 total | ✅ `total: typeof data.total === 'number' ? data.total : 0`，来自 `ProductVO.SearchResult.total`（int，序列化成数字不会被转字符串） |
| 未输入态占位文案 | ✅ 未搜过「搜本校闲置：书名、型号、关键词」，搜过收短为「搜本校闲置」 |
| 历史标题 + 清空 | ✅ `.sect-h` 26rpx/500 + `.sect-more` 24rpx，`clearHistory` 清 storage 并清空列表 |
| 空历史整块隐藏 | ✅ `wx:if="{{history.length}}"` 整块隐藏，「还没有搜索记录」已删 |

**排序值 NEW/PRICE_ASC/PRICE_DESC 去后端核过：**

- `ProductEnums.Sort.parse()`：`name.trim().toUpperCase(Locale.ROOT)` → `valueOf(...)`，非法值**静默回落 NEW**（不报错）。
- 枚举定义正好是 `NEW, PRICE_ASC, PRICE_DESC` → **新值精确命中**。
- 旧值 `'new'` → `NEW` ✅、`'price_asc'` → `PRICE_ASC` ✅ → **新旧值都能被接受，改动只增不减，没把能用的改成不能用的**。
- 附带收益：旧代码第三个档位是 `'price_desc'` 但在老 `onSort` 里点「价格」传的是 `'price'`（会被 toUpperCase 成 `PRICE` → 非法 → **静默回落 NEW**），这次改成 `PRICE_ASC`⇄`PRICE_DESC` 切换，**顺手修掉了一个静默失效的 bug**。

---

## 三、回归

| # | 检查项 | 结果 |
|---|---|---|
| 1 | `custom-tab-bar/`、`app.json`、`app.wxss` 是否零改动 | ✅ **零改动**。三份文件 mtime 分别是 `10-26 23:25:12`（index.js/wxml）、`10-26 23:41:29`（app.json）、`10-26 23:43:59`（app.wxss）、`10-26 23:43:40`（index.wxss），均落在**第二批**时间窗；本批动手窗是 `10-27 00:11:53 → 00:16`。`find -newermt "2026-10-27 00:08"` 的结果里**不含**这三个文件 |
| 2 | 越界检查 | ✅ 本批窗口内仅 12 个文件，全部在四个目标目录内。`order-detail/{index.js,index.wxml}`（00:10:06）与 `pay-result/{index.js,index.wxml}`（00:10:00）虽晚于 00:08，但**早于本批第一个文件 school-select/index.wxml（00:11:53）**，属第二批收尾；`mobile-ui-fix-batch2.md` 写于 00:10:23，时间线自洽 |
| 3 | `python3 tools/selfcheck.py` | ✅ `页面 24 · tabBar 5 · 错误 0` |
| 4 | 四个 `node --check` | ✅ school-select / home / category / search 全部通过 |
| 5 | 死绑定检查 | ✅ 脚本抽取 4 页 wxml 全部 `{{ }}` 标识符与 `data` key 比对，**无悬空引用**；剩余未匹配项均为 loop item 属性（`item.cover`/`item.metaText` 等）、字符串字面量（`'NEW'`/`'PRICE_ASC'`）、类名字面量（`'on'`/`'hot'`/`'dot'`） |
| 6 | `.chip.on` 页面级补充是否生效 | ✅ home：wxss 有 `.chip.on{background:var(--primary);color:#fff;box-shadow:none;font-weight:500}`，wxml 有 `class="chip on"`。**category / search 无同类问题**：category 只用 `.sort-item.on`（页面级已定义），search 的 `.hist-chip` 无选中态需求、`.sort.on` 页面级已定义 |
| 7 | 图标资源 | ✅ `icon-right / icon-check / icon-empty-box / icon-left / icon-down / icon-bell / icon-search / icon-heart / icon-refresh` 全部存在于 `styles/icons.wxss`，无空图标 |
| 8 | 全局 `.searchpill` 冲突 | ✅ `app.wxss` 的 `.searchpill`（88rpx/28rpx/`--soft-2`）正是设计口径，home 直接复用；category/search 页面级同名覆盖（76rpx）因页面 wxss 后加载而生效 |

---

## 四、必须先修（按严重度）

| # | 级别 | 问题 | 位置 | 修法 |
|---|---|---|---|---|
| 1 | **P1** | 错误态「重新加载」按钮点了没反应：`bindtap="refresh"` 把事件对象当 `silent`，`error` 永不复位 | `pages/home/index.wxml:83` + `pages/home/index.js:67` | wxml 改 `bindtap="onRetry"`，`onRetry(){ this.refresh(false) }`；或 `refresh(silent)` 内改判 `const silentMode = silent === true` |
| 2 | **P1** | P01 首屏 235 行 / 展开 1365 行，`/schools` 无分页 | `pages/school-select/index.js:5,65-72` | 每组 `schools.slice(0, 5)` + 组内「查看该校全部」；或后端 `/schools` 加 `limit`；或改按 `province` 分组（31 组，每组再截断） |
| 3 | **P1** | 协议条缺《隐私政策》链接（合规） | `pages/school-select/index.wxml:85` | 补 `《隐私政策》` 链接到 `/pages/agreement/index`（该页已含隐私章节），或读 `PublicConfigVO.privacyUrl` |
| 4 | P2 | 骨架行高 67px vs 真实 60px | `school-select/index.wxss:69` | 改 `120rpx` |
| 5 | P2 | `hasActiveOrder` 死字段，FR-105 弹窗永不触发 | `school-select/index.js:17,106` | 从 `GET /orders?status=...` 或 `/user/overview` 取真实值；取不到就删掉这段死代码 |
| 6 | P2 | 勾选框热区 18px | `school-select/index.wxss:172` | 用 `::after` 扩到 44px 透明热区 |
| 7 | P2 | 分类页 `onReachBottom` 永不触发（遗留） | `category/index.wxss` `.cat-page/.pane` | `.pane` 改 `bindscrolltolower`，或取消内层滚动改页面滚动 |

---

## 五、缺数据区块的处理建议

| 区块 | 该补接口 / 还是可降级 | 建议 |
|---|---|---|
| **P01 定位推测卡** | **唯一真被数据卡死的**（`ct_school` 无经纬度，需 `ALTER TABLE` 加 lat/lng 或新增 `GET /schools/nearby?lat=&lng=`） | 短期：**可用现有数据做替代降级** —— 把已有的 `hot`（`SchoolVO.ListData.hot`，真实）渲染成设计稿 `.near` 的同一张白卡：图标换 `icon-fire`/`icon-school`、文案「热门推荐 · 共 N 所在售」+「进入」，**不写「定位推测」四个字**（不改语义、不编地址）。用户感知上「首屏有一张推荐卡」，与设计稿缺口对齐。中期再补经纬度 + nearby。 |
| **P01 省份分组头** | 补接口（2 行） | `SchoolVO.Item` 加 `province`，`Item.from()` 传 `school.getProvince()`；前端分组头改 `{{item.province}} · 共 {{n}} 所`。注意 **`Group` 仍需按 `province` 重新聚合**才有设计稿效果，只加字段不够。 |
| **P01 学校行副行计数** | 补接口（中等成本） | `Item` 加 `onSaleCount`：`SchoolMapper` 一条 `SELECT school_id, COUNT(*) … WHERE status=0 GROUP BY school_id`，与学校列表 join。`studentCount` 无统计口径，**建议永久不做**（保留 city 即可）。 |
| **P03 二级筛选 chips** | **建议不做** | 后端要新增子分类体系（`ct_category.parent_id` 有列无数据），成本远大于收益。或者做**降级**：把 chips 换成「本校在售 Top 4 分类」（用 `CategoryVO.Item.onSaleCount` 排序取前 4），视觉与设计稿一致，且点一下就是真实筛选。 |
| **P04 最近成交** | **可立刻降级，不需要新接口** | 设计稿的卡片内容就是「关键词 + 本校 N 件在售」，而 `CategoryVO.Item.onSaleCount` 正好是按 token `schoolId` 统计的真实在售数。做法：`GET /categories` → 2 列 grid（8 格或 4 格），主文案分类名、副文案「本校 {{onSaleCount}} 件在售」，点击进 `/pages/category/index?categoryId=`。标题从「最近成交」改「热门分类」，副标题「按校内热度」可保留。**约 30 行 wxml + 20 行 wxss，零编造数据。** |
| **P04 本校热搜** | 补接口（推荐）或降级 | 根治：`GET /products/hot-keywords?limit=4 → [{kw, count}]`（对 `ct_subscription.keyword` 或搜索日志聚合，25 行）。降级：用 `GET /wanted?limit=4` 的真实求购标题（`WantedVO.Card.title`），标题改「本校同学在找」、去掉右侧热度值 —— 数据真实，但与「求购广场」tab 内容重叠，价值一般。 |

**对第四节（诚实评估）的回答：**

- 用户在 P01 上感知是「**页面缺了一块**」：设计稿首屏最上方就是定位卡，现在是「搜索框 + 热门 chips + 直接进列表」，引导感弱了一档，但不算坏页面。
- P03 二级筛选感知是「**本来就该有但现在没有**」：设计稿里它占了右栏第一行，用户在分类页想再缩小范围时会找不到入口。不过左栏已覆盖一级筛选，功能可用。
- P04 未输入态感知是「**页面明显空了一半**」：只剩「搜索历史」一条，下面是空的。这是三处里**用户感知最差**的，而且恰恰是**最容易补的**（`/categories` 现成）。
- 结论：**定位卡与最近成交都应该用降级方案做掉**，只有「热搜（带热度值）」和「省份分组」真正需要后端配合。

---

## 附：自检输出（本机复跑）

```
$ cd miniprogram && python3 tools/selfcheck.py
页面 24 · tabBar 5 · 错误 0

$ node --check pages/school-select/index.js && node --check pages/home/index.js \
  && node --check pages/category/index.js && node --check pages/search/index.js
OK pages/school-select/index.js
OK pages/home/index.js
OK pages/category/index.js
OK pages/search/index.js
```

## 附：学校规模核算（P01 首屏依据）

`V5__school_full_list.sql` 实测 1365 行，按 `pinyin` 首字母分布：

| 组 | A | B | C | D | E | F | **前 6 组累计** | G | H | … | S | X | Z |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 所数 | 29 | 59 | 82 | 41 | 1 | 23 | **235** | 98 | 209 | … | 178 | 110 | 109 |

共 21 个字母组、31 个省份。`COLLAPSED_GROUPS = 6` → 首屏 235 行（≈1410 个节点）；「查看全部学校」→ 1365 行（≈8190 个节点 + 约 300KB setData）。

---

# 第二轮复核（6 条回修 + 删除操作）

> 复核时间窗：`10-27 00:20` 之后。复核方式：逐行读源码 + 按 `applyGroups` 算法自行推导行数 + 脚本比对绑定/处理器。
> 本轮回修涉及 8 个文件：`home/{index.js,index.wxml}`、`school-select/{index.js,index.wxml,index.wxss}`、`search/{index.js,index.wxml,index.wxss}`。

## 结论

**可交付。** 6 条回修中 **5 条 ✅ 完全达成、1 条 ⚠️ 达成目标但引入一处 13px 视觉偏差**；删除操作干净；回归全过。剩余 2 个 P2（1 行 CSS、1 行图标类名）不阻塞发布。

---

## 一、6 条逐项

### 1. 首页重试回归 —— ✅ 已修

| 检查点 | 实际值 |
|---|---|
| `onRetry` 是否真加了 | ✅ `home/index.js:72-74`：`onRetry() { this.refresh(false) }`，并带注释说明「不能直接把 bindtap 指向 refresh」 |
| wxml 是否真改绑 | ✅ `home/index.wxml:83`：`bindtap="onRetry"`。全文件 grep `bindtap="refresh"` **零命中** |
| `error` 是否真能复位 | ✅ `refresh(false)` → `!silent` 为真 → `setData({ loading: true, error: false })` 执行；成功分支 `loading:false` 且 `error` 保持 false → 渲染商品流；失败分支回 `error:true`（逻辑正确） |

### 2. P01 截断 —— ✅ 已修（首屏 26 行，我自己推的）

`GROUP_PREVIEW = 5`（`index.js:7`）存在。按 `applyGroups()` 逐行推导初始态（`showAll=false`、`kw=''`、`_groupLimit={}`）：

```
expanded = false → shown = groups.slice(0, 6) = [A, B, C, D, E, F]
每组 limit = _groupLimit[letter] || 5，schools = g.schools.slice(0, limit)
```

| 组 | A | B | C | D | E | F | **合计** |
|---|---|---|---|---|---|---|---|
| 该组总数 | 29 | 59 | 82 | 41 | **1** | 23 | 235 |
| 实际渲染 | 5 | 5 | 5 | 5 | **1** | 5 | **26** |
| moreCount | 24 | 54 | 77 | 36 | **0** | 18 | — |

**首屏学校行 = 26 行**（E 组只有 1 所，故不是 30）。加上 6 个分组头 + 5 个「查看本组全部」（E 组 `moreCount=0` 不出）+ 1 个「查看全部学校」+ 热门推荐卡 1 + 页头 2 + 搜索框 1。节点数约 173 + 固定项，**从 1410 降到约 200**。工程师说的「26 行 + 5 个组内展开 + 6 个分组头」**核算一致，可信**。

| 检查点 | 实际值 |
|---|---|
| 首屏是否真有界 | ✅ 26 行 |
| 「查看本组全部 N 所」是否只放开该组 | ✅ `expandGroup(e)` 只写 `this._groupLimit[letter] = MAX_SAFE_INTEGER` 再 `applyGroups()`；`shown` 仍是 `groups.slice(0, 6)` → **只放开点击的那一组**，其余组仍 5 行 |
| 「查看全部学校」是否只放开分组数 | ✅ `onShowAll` 只置 `showAll=true`，`limit` 仍取 `_groupLimit[letter] \|\| 5` → 21 组 × 5（E 为 1）= **101 行上限**，**不是 1365 行**，修复有效 |
| 分组头「共 N 所」是否改成 `item.total` | ✅ `index.js:105` `total: g.schools.length`；`index.wxml:45` `共 {{item.total}} 所`。**若仍取 `item.schools.length` 会恒为 5，已改正** |

⚠️ 两个需知晓的行为（非缺陷，但要有意识）：

1. **「查看全部学校」文案与实际不符**：现在只放开「分组数」，每组仍是 5 行。用户点「查看全部」后看到 101 行 + 21 个「查看本组全部」，标签承诺「全部」但行为是「更多」。建议改文案为「查看更多学校」，或点开时把每组上限提到 20。
2. **搜索态也按每组 5 行截断**：`expanded = showAll || !!kw` 只放开「组数」，组内 limit 仍 5。搜「大学」时每组只显示 5 条 + 「查看本组全部 N 所」。比原来（搜索时全量渲染数百行）更好，但用户可能误以为该组只有 5 条结果——已有展开链接兜底，可接受。

### 3. 协议条 —— ⚠️ 达成目标，但引入 13px 视觉偏差

| 检查点 | 实际值 |
|---|---|
| 两个协议名是否都可点 | ✅ `index.wxml:97`：`《校园集市用户协议》` 与 `《隐私政策》` 各包一个 `<text class="ag-link" catchtap="goAgreement">`，两者都能跳 `/pages/agreement/index` |
| `.cb-hit` 是否 44px | ✅ `width/height: 88rpx` = 44×44px |
| **勾选框视觉位置是否变** | ✅ 基本没变：新位置 `padding-top 24rpx − 26rpx + (88−36)/2` = **24rpx=12px**；设计稿 `padding-top 12px + cb margin-top 1px` = 13px → **−1px，可忽略**。左边缘 = `32 − 26 + (88−36)/2` = **32rpx=16px**，与设计 `padding-left 16px` **完全一致** |
| **布局是否真的不变** | ❌ **不成立**。`margin: -26rpx 0 0 -26rpx` **缺了 right 的 −26rpx**，导致 `.cb-hit` 的 margin box 宽度 = 88rpx 而非 36rpx，把后面的 `.agree-p` 顶走 |

**协议文案实际偏移计算：**

| | 文案左边缘 | 文案可用宽度 |
|---|---|---|
| 设计稿（`padding-left 16px` + `cb 18px` + `gap 10px`） | **44px（88rpx）** | 630rpx |
| 第一轮实现（`.cb` 36rpx，无负 margin） | **44px（88rpx）** ✅ 精确 | 630rpx |
| 第二轮实现（`.cb-hit` 88rpx + margin-left −26rpx） | **57px（114rpx）** ❌ | 604rpx（−13px） |

推导：content 区宽 686rpx；`.cb-hit` margin box = 88 − 26 = 62rpx；`gap` 20rpx；`.agree-p` 起点 = 32 + 62 + 20 = **114rpx**。

文案是 44 字 22rpx，604rpx 下仍是 2 行（与 630rpx 行数相同），**只有左边缘右移 13px**，不改行数、不遮挡、不与任何元素重叠。

**一行修法**：`.cb-hit { margin: -26rpx; }`（四边都给 −26rpx，margin box 回到 36rpx，`.agree-p` 即回到 88rpx）。

附带：`.cb-hit` 上边 `−26rpx` 使其 border box 顶边落在 `.agree` 顶边框上方 **1rpx（0.5px）**，透明热区溢出 0.5px，无视觉、无交互影响。

### 4. 最近成交 —— ✅ 已按设计稿 1:1 还原

| 检查点 | 实际值 |
|---|---|
| 是否用 `GET /categories` 的 `onSaleCount` | ✅ `search/index.js:104` `api.get('/categories')` |
| 是否真降序取前 6 | ✅ `.filter(onSaleCount>0)` → `.sort((a,b)=>b.onSaleCount-a.onSaleCount)` → `.slice(0,6)` |
| `onSaleCount` 为 0 是否不展示 | ✅ `typeof c.onSaleCount === 'number' && c.onSaleCount > 0`；未选校时后端恒返 0 → **整块自然隐藏**，`catch` 也回落 `trending: []` |
| 副行文案 | ✅ `本校 {{item.count}} 件在售`（22rpx `--hint`） |
| 标题右侧 | ✅ `按校内热度`（24rpx `--sub`），标题 `最近成交` 26rpx/500 |
| 2 列 grid 规格 | ✅ 逐项对上：`grid-template-columns:1fr 1fr` / `gap:16rpx`(8px) / `.guess-item` `padding:24rpx 26rpx`(12px 13px) / `radius:24rpx`(12px) / 主行 26rpx(13px) `--ink` / 副行 22rpx(11px) `--hint` / `margin-top:6rpx`(3px) |

⚠️ 保留意见（P2，非缺陷）：标题沿用设计稿「最近成交」，但卡片内容是在售数。**设计稿本身就是这样写的**（`<em>本校 9 件在售</em>`），前端没编成交量，副行文案诚实。若产品介意，把标题换成「热门分类」即可。

### 5. 定位卡 → 热门推荐卡 —— ✅ 文案纪律达标，⚠️ 图标语义需换

| 检查点 | 实际值 |
|---|---|
| 是否真不含「定位推测」与地址 | ✅ **全站 grep `定位/地址/经纬度` 仅 3 处命中，全部是代码注释**（`wxml:21` HTML 注释、`js:25` 行内注释、`js:71-72` JSDoc）。用户可见文案只有：学校名（接口真实值）、`热门推荐`、`热门推荐 · 共 N 件在售`、`进入` —— **零地址、零地域描述** |
| 数据是否取 `hot` | ✅ `loadNear()` 取 `this.data.hot[0]`（`GET /schools` 返回的 `SchoolVO.Hot`，真实 is_hot=1 数据） |
| `onSaleCount` 取不到是否不显示 0 | ✅ 两段保护：先置 `sub:'热门推荐'`，取到后 `n > 0 ? \`热门推荐 · 共 ${n} 件在售\` : '热门推荐'`；`catch` 里**不 setData**，保留纯「热门推荐」。**任何分支都不会出现「0」** |
| ⚠️ 图标 | **仍是 `icon-location`（地图定位针）**。文案已改成「热门推荐」，但定位针在视觉上继续暗示「这是根据你的位置推荐的」。`styles/icons.wxss` 里没有 `icon-fire`/`icon-school`，但有现成的 `icon-star` —— 建议改 `icon-star`（1 行类名） |

### 6. 二级筛选 —— ✅ 确认没硬做，文档已写明前置条件

- 代码：`category/index.wxml` 中**没有**任何二级 chips 结构，`category/index.js` 无 `children` 相关逻辑。
- 文档 `mobile-ui-fix-batch3.md` 第 2 轮第 6 节原文：「`ct_category` 仅 10 行、`parent_id` 全为 0……**这需要产品先建二级分类体系**（子分类表 + `Item.children`），不是前端能硬做的；已在该页缺口表中写明，不再尝试用一级分类顶替。」✅ 表述准确。

---

## 二、删除「热门学校」chips 的确认

| 检查点 | 实际值 |
|---|---|
| 删除是否彻底 | ✅ `pages/school-select/` 三文件 grep `hotwrap / hot-grid / hot-item` **零命中**（wxml 无结构、wxss 无样式、js 无 handler） |
| `hot` 是否还有消费方 | ✅ 有：`loadNear()` 消费 `hot[0]` 渲染热门推荐卡。**`/schools` 请求本来就一并返回 `hot`，不存在多发的请求** |
| 首屏是否显空 | ✅ 不显空。首屏结构 = 页头（24px h1 + 12px 说明）+ 44px 搜索 + 热门推荐白卡 + 6 个分组头 + 26 行学校；与设计稿 p01 同构（设计稿就是「页头 + 搜索 + .near 卡 + 省份分组 + 查看全部」），信息密度反而比 chips 版更接近设计 |

⚠️ 一个数据侧观察（P2，设计取舍非缺陷）：`hot` 共 **8 所**（北大/清华/人大/复旦/上交/浙大/南大/武大），昵称卡只消费 `hot[0]`（北大，`sort=10` 最小）。**其余 7 所失去快捷入口**，只能通过字母分组查找。设计稿本身也只有一张 `.near` 卡，所以这是设计取舍；若产品想保留快捷入口，可把该卡做成横向可滑的多校卡。

---

## 三、回归

| # | 检查项 | 结果 |
|---|---|---|
| 1 | `custom-tab-bar/`、`app.json`、`app.wxss` 零改动 | ✅ mtime 仍为 `10-26 23:25:12`（custom-tab-bar js/wxml）、`23:43:40`（index.wxss）、`23:41:29`（app.json）、`23:43:59`（app.wxss）——全部落在第二批窗口，**本轮 00:20 之后未被触碰** |
| 2 | 越界检查 | ✅ `find -newermt "2026-10-27 00:20"`（排除 node_modules/target）仅 10 个文件：4 个目标目录的 8 个页面文件 + 2 个文档（`mobile-ui-fix-batch3.md`、本复核文件）。**server/、sql/、design/、tools/ 零改动**。`category/` 本轮未改（无需改） |
| 3 | `python3 tools/selfcheck.py` | ✅ `页面 24 · tabBar 5 · 错误 0` |
| 4 | 四个 `node --check` | ✅ school-select / home / category / search 全部通过 |
| 5 | 死绑定（本轮新增两块重点查） | ✅ 脚本抽取 4 页 `{{ }}` 全部标识符与 `data` key 比对，**无悬空引用**。新增块逐项确认：`nearSchool` / `nearSchool.id` / `nearSchool.name` / `nearSchool.sub` ✅ 均在 data；`trending` / `item.name` / `item.count` / `wx:key="id"` ✅ 均在 `trending` 元素上；`item.total` / `item.moreCount` / `item.letter` ✅ 均由 `applyGroups()` 写入 `visibleGroups` |
| 6 | 事件处理器是否存在 | ✅ 脚本比对 wxml 的 `bind*/catch*` 与 js 方法：school-select 6 个、home 11 个、category 5 个、search 9 个，**missing = 0**（含新增的 `expandGroup`、`goCategory`） |
| 7 | 图标资源 | ⚠️ `icon-location` 存在（不报错），但语义与「热门推荐」不符（见上） |

---

## 四、放行判断

**放行。** 6 条回修中 5 条完全达成、1 条达成目标且只留一处 13px 的水平偏移；删除操作干净、无死代码、`hot` 未浪费；回归零问题。

| 剩余项 | 级别 | 是否阻塞 | 修法（均为 1 行） |
|---|---|---|---|
| `.cb-hit` 缺 right 负 margin → 协议文案左边缘 44px→57px | P2 | 否 | `.cb-hit { margin: -26rpx; }` |
| 热门推荐卡仍用 `icon-location` | P2 | 否 | `.near-ic` 的类名换 `icon-star` |
| 「查看全部学校」文案与行为（只放开分组数）不符 | P2 | 否 | 改文案「查看更多学校」 |
| `hasActiveOrder` 死字段（第一轮已报，未修） | P2 | 否 | 接真实数据或删死代码 |
| `.sk-row` 134rpx vs 真实行 120rpx（第一轮已报，未修） | P2 | 否 | 改 `120rpx` |
| 分类页 `onReachBottom` 不触发（遗留） | P2 | 否 | `.pane` 改 `bindscrolltolower` |
