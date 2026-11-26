# 前端逻辑说明

## 全局视觉口径

- **底部主按钮设计语言（2026-10-27 起统一）**：纯主色 `#FF5A2E` 胶囊（`border-radius: 999rpx`）+ "+"图标带半透明白圆底 `rgba(255,255,255,.22)` + 品牌色柔影 `0 12rpx 28rpx rgba(219,69,0,.24)` + 按压 `scale(.97)`。容器**完全透明**（`background: transparent; border-top: 0`），只留按钮悬浮，无白条无边框。已应用：求购广场底部、发布闲置底部、商品详情底部"立即购买"（胶囊化+柔影，无图标因语义不同）。
- **价格色（2026-10-27 起，仅移动端小程序）**：商品价格文字统一用 `--primary`（#FF5A2E），¥ 符与数字同色。
  - 已覆盖：全局 `.price` / `.price-cny`、首页 `.prow`、分类 `.item-price`、搜索 `.res-price`、收藏 `.pprice`、我的发布 `.mprice`、商品详情 `.pblock .price-lg` 与 `.sim .price`、订单确认 `.cprice` + `.totalnum`、订单详情 `.oprice`、订单列表 `.foot-price`、支付结果 `.amount` / `.sum-price`、求购列表 `.wbudget .b`、求购详情 `.budget` / `.sim-price`。
  - 保持中性的：辅助参考价（`.orig-hint` 卖家购入价、`.strike` 划掉原价、`.price-ref-*` 同类均价）、金额明细表 `.kv .v`（服务费/扣减行内一致性优先）、发布页表单输入区（`.priceinput`）。
  - 保留语义色的：退款金额（`.oprice` 在 refund-apply，`--danger`）、收入/到手（`my-income`、`order-detail .money-big`、`.kv.total .v.settle`，`--primary-deep`）。
  - 可访问性备注：#FF5A2E on #FFF ≈ 3.4:1，价格字号 28–52rpx（14–26px）属中大字号可接受；若要求更稳，可整体切到 `--primary-deep` #DB4500（≈5:1）。

## 登录态判定（v1.3「真登录」口径）

- 判定式：`isLogged = !!globalData.token && isExplicitLogged()`。`mk_logged_explicit` 只能由 `explicitLogin()`（登录页 `onLogin`）写入，静默续期的 `doLogin()` 不写。
- **任何"清缓存但保留登录"的代码只能用 `AUTH_STORAGE_KEYS`**（`mk_token` / `mk_school` / `mk_logged_explicit` / `mk_phone_checked`）。手写数组漏掉标记键 → token 还在、请求照常通过鉴权，但「我的」判成游客，表现为「明明登录了却显示未登录」（2026-10-27 已修，设置页 `onClearCache`）。
- 退出登录必须走 `clearAuth()`（token + 标记 + 手机号核实缓存一起清）。只删 `mk_token` 会留下标记，之后一次静默续期就让账号"复活"成已登录。
- 游客态不要请求鉴权接口（`/user/me`、`/subscriptions` 等）：401 会触发 request 层静默 `doLogin`，凭空造出「有 token 无标记」的孤儿身份。设置页已加 `if (!app.globalData.token) return` 守卫。
- `profile.onShow` 兜底自愈：有 token 但标记缺失时向 `/user/me` 核实，`hasPhone=true`（必然走过登录页）则补标记恢复登录态；无手机号的孤儿 token 仍判游客（保持防伪登录口径）。
- **2026-10-27 修复：「明明登录了，我的页显示未登录」根因**——`request.js` 的 `module.exports` 行损坏（此前一次未完成的编辑把行写成 `... imgUrl }healExplicitFlag, imgUrl, AUTH_STORAGE_KEYS }` 的非法语法）：① 语法错误本身会导致所有 require 该文件的页面崩溃；② 修复时确认 `healExplicitFlag` 此前未导出，`profile` 解构得 `undefined`，「有 token 无标记」走自愈路径时 `healExplicitFlag()` 直接 TypeError，`isLogged` 停留初始 `false` → 显示未登录。现完整导出 `healExplicitFlag` 与 `AUTH_STORAGE_KEYS`，自愈链路恢复。
- **2026-10-27 二轮优化：登录态判定统一收口**（修「登录了，我的页仍显示未登录」的网络分支 + 各页口径分裂）：
  1. `healExplicitFlag` 三态化：`true`=确认真登录（补标记 + 顺带缓存 `_phoneChecked=true`，`requireLogin` 后续不再重复查 `/user/me`）；`false`=确认非真登录（无 token / 未绑手机号的孤儿 token）；**`null`=网络异常无法确认**——此前 catch 里一并 `return false`，后端抖一下/超时就把已登录用户判成游客且无重试，这是「登录了显示未登录」在网络侧的直接根因。
  2. `profile.selfHealLogin` 区分三态：`true`/`null` 都显示已登录并 `load()`（网络差时数据拉不到由 `load` 的 catch 兜底空数据，但绝不把已登录用户显示成「点击登录」）；仅 `false`（服务端明确说没绑过号/无 token）才判游客。
  3. `publish.onShow` 判定从同步改为异步（修口径分裂）：先 `healExplicitFlag()` 自愈，仅 `false` 弹「去登录/先逛逛」引导；`null` 信 token 不弹——与「我的」页同口径，消除「我的页说已登录、发布页弹未登录」的矛盾。
  4. `requireLogin` 拦截语义不变（`false`/`null` 都拦去登录页，写操作安全第一）。
  5. `profile.onShow` 顺带 `consumeAfterLogin()` 清理无消费方的动作残留（`'profile'`/`'alert-settings'`），防止被发布页误取。
  6. `settings.onDelete` 注销改走 `clearAuth()`：原手动清理漏了内存 `_phoneChecked`，可能让同微信重新注册的新号继承「已绑号」缓存、绕过手机号门槛。
- **2026-10-27 三轮修复：杜绝「游客打鉴权接口 → 401 静默 doLogin 造孤儿 token」**（全面检查各页面登录态展示后收口）：
  1. **消息 tab 页加游客守卫**（`pages/messages/index`）：`onShow` 无 token 直接 `setData({ loading:false, guest:true })` 返回，不再请求 `/messages/unread-count` 与 `/messages`。此前游客切到消息 tab 会 401 → request 层静默 doLogin → 落下「有 token 无标记」的孤儿 token，「我的」页随即判游客——这是「登录了显示未登录」的隐藏来源。
  2. **四个个人数据页加游客守卫**（`favorites` / `my-orders` / `my-listings` / `my-income`）：`onShow` 无 token 显示「登录后查看」空态，不请求鉴权接口。
  3. **profile 游客态「我的收藏」cell 改绑 `onAvatarTap`**：游客点收藏先跳登录，不再直进收藏页打鉴权接口。
  4. **settings 页与「我的」页口径统一**：`loadMe` / `loadAlertSummary` 判定从「只看 token」改为「`isExplicitLogged()` 真登录标记」，孤儿 token 不再显示成已登录。
  - **落地状态（2026-10-27 完成）**：以上 4 项全部实现——messages/favorites/my-orders/my-listings/my-income 五页 js 均有 `guest` 空态 + `onLoginTap`（`requireLogin(null)` 登录成功回本页自动加载）+ refresh 守卫；my-income 的汇总卡请求（`/settlements/summary`）已并入 `refresh()` 登录态分支；六个改动 js 均通过 `node --check`。

## 昵称规则（2026-10-27）

- 微信自 2022-10-25 起收回 `wx.getUserProfile`：该接口只返回默认灰头像与「微信用户」，服务端 `code2session` 也不下发昵称，**无法静默获取真实微信名**。
- 现行方案：**后端在首登建号时随机生成昵称**（形容词 + 名词，如「安静的柠檬」）；已有账号昵称为空时，下次登录自动补齐并落库。
- 昵称由 `/auth/login` 的 `user.nickname` 与 `/user/me` 的 `nickname` 下发，前端各页直接展示，无需额外请求或交互。
- 用户仍可通过 `PUT /user/profile` 自定义昵称（2-20 字，空值回落「校园用户」）；服务端只在「昵称为空」时随机生成，不会覆盖用户已设置的名字。

## 收款授权（免确认收款，2026-10-27）

- 背景：迁移 MagicSenior 的微信商家支付方案后，卖家**必须先授权「免确认收款」**，成交后的货款才能直接进微信零钱；未授权时走「需收款人确认」兜底（每笔手动确认，24h 不确认微信关单退款）。
- 新增工具 `utils/transfer-auth.js`（TA01~TA03）：
  - `fetchStatus()` → `GET /transfer-auth/status`，返回 `{ status, authorized, enabled, authorizationId }`；`status` 0 未授权 / 1 授权中 / 2 已授权；`enabled=false`（本地未开通商家转账）时前端跳过门槛。
  - `ensureAuthorized()`：已授权直通 → 授权中先 `POST /transfer-auth/reset` → `POST /transfer-auth/init` 拿 `packageInfo` → `wx.requestMerchantTransfer({ mchId, appId, package })` → 轮询 3 次（间隔 800ms）等授权生效。用户取消返回 `false`。
  - 商户号/AppID 常量放在 `utils/config.js` 的 `MCH_ID` / `APPID`（须与后端 `WX_MCH_ID` / `WX_APPID` 一致）。
- 发布闲置（`pages/publish/index`）：`submit()` 在登录门之后、上传图片之前增加**发布前强门槛**——仅新增商品（非编辑态）调用 `ensureAuthorized()`；未授权提示「完成收款授权后才能发布」并中止；后端 `3402` 兜底提示「请先完成收款授权」。授权弹窗由微信原生 `wx.requestMerchantTransfer` 拉起，无需自绘页面。
- 我的收入（`pages/my-income/index`）：汇总卡下方新增授权状态卡（`auth-card`）——已开启显示「成交后货款会自动转入微信零钱」；未开启/处理中显示「去授权 / 继续授权」按钮，点击 `authorizeFromPage()` 拉起授权并刷新状态。`enabled=false` 时整卡不展示，本地开发无商户配置也能正常查看收入页。
- 兼容性：未授权用户仍可正常浏览、下单、确认收货；授权只影响卖家发布与结算到账方式，不改变任何订单状态码。

## 页面列表

- [x] 商品分类（`pages/category/index`）：
  - 布局：左侧一级分类竖列（白栏 + 米色选中行 + 主色竖条）+ 右侧商品列表。
  - 顶部筛选/排序**分两行**（2026-10-27 用户反馈「全挤在一行」后调整，与设计稿 `design/p03-category.html` 的「二级筛选行 + .sort 行」一致）：
    1. 第一行 `.filterbar`：成色、价格区间两个 pill（原生 `picker` 触发，展开项为「全部成色 / 几乎全新 / 轻微使用 / 明显使用」「全部价格 / ¥0-50 / ¥50-200 / ¥200+」），选中项主色字 + 浅主色底。
    2. 第二行 `.sortbar`：最新 / 价格升序 / 价格降序，命中项主色深字加粗。
  - 2026-10-27 易误触优化：① 筛选 pill 改为等宽 `flex:1`（两个按钮各占半行，热区更大），高度 56→68rpx，字号 24→26rpx；② 排序改为**分段控件**（`--soft-2` 胶囊底 + 三等分段，每段 64rpx 高、字号 26rpx，选中段白底 + 主色深字），段间 8rpx 间隙让热区边界清晰，不再靠相邻纯文字判断点没点中。
  - 筛选维度口径（D3 已拍板）：成色与分类正交，切分类保留筛选值；后端 `GET /products` 原生支持 `condLevels`/`priceMin`/`priceMax`。

- [x] 商品详情（`pages/product-detail/index`）：
  - 2026-10-27 UI 优化：
    1. 画廊→内容区圆角上翻衔接：价格白卡上翻 28rpx 盖住图片底部（电商详情经典手法），指示点上移避让。
    2. 底部主按钮（立即购买/管理我的商品）胶囊化 + 品牌色柔影，与求购广场底部按钮统一设计语言；禁用态去阴影。
    3. 修复描述卡"发布者"硬编码后缀"· 学生自选学校"（后端只下发学校名，直接展示）。
    4. 举报行去白卡轻量化：居中灰字 + 主色"举报该商品 ›"链接。
    5. 价格色：保持 `--primary`（全局价格色口径见上，不动）。
  - 2026-10-27 v3 重新设计（基于当前线上版，设计稿 `design/p05c-product-detail-v3.html`，用户拍板）：
    1. **去掉「同类均价」（`.price-ref`）与「平台担保」（`.trust`）两块**：主卡精简为 价格/标题/stats/标签，首屏信息更聚焦（产品要求）。同步删除 js 中 `/ai/price-reference` 请求（避免死代码与无效请求）与骨架屏 `sk-trust` 占位。
    2. **卡片语言升级**：白卡圆角 32→40rpx（主卡 `.pblock` 顶部 32→48rpx 承接画廊），加极轻投影 `0 4rpx 24rpx rgba(36,23,18,.06)` 分层，替代发丝描边感。
    3. **价格与标题加重**：`.pblock .price-lg` 52→56rpx、字重 700；`.detail-title` 字重 500→600。
    4. **画廊计数徽章毛玻璃化**：底色改暖黑 `rgba(36,23,18,.45)` + `backdrop-filter: blur(6px)`。
    5. **卖家头像主色光环**：`box-shadow: 0 0 0 4rpx #fff + 0 0 0 6rpx rgba(255,90,46,.22)`。
    6. **相似闲置卡**：缩略图圆角 24→28rpx + 轻投影。
    7. **底部操作栏**：毛玻璃悬浮（`rgba(255,255,255,.97)` + blur(12px)），去 `border-top` 改上抛阴影 `0 -8rpx 24rpx`；收藏/聊一聊/立即购买三键不变，购买键保留胶囊+柔影（全局口径）。
    - 注：标签本就全胶囊（全局 `.tag` 为 `--r-pill`），成色=`.tag-gray` 中性底 / 交付=`.tag` 主色底 / 跨校=`.tag-warn` 琥珀底，主次语义已符合设计，无需改动。

- [x] 求购广场（`pages/wanted/index`）：
  - UI 组成：引导条 → 分类 chips 横滑 → 求购卡片列表（骨架屏/空态）→ 底部固定全宽"发布求购"主按钮。
  - 页面内不设大标题：导航栏已显示"求购广场"，页内大标题重复（2026-10-27 用户反馈移除，同时移除原右上角"+ 发求购"胶囊，发布入口唯一化为底部主按钮）。
  - 发布求购入口（唯一）：底部固定全宽按钮，点击跳转 `pages/publish-wanted/index`。空态时卡片区域内的"发布求购"按钮为辅助入口。
  - tabBar 中间橙色"+"按钮为发布商品入口（`pages/publish/index`），与本页发布求购入口功能不同。
  - 2026-10-27 变更记录：先删除底部大按钮保留右上角胶囊（方案一）；用户体验后反馈"还是放下面"，最终恢复底部大按钮并移除页内大标题与右上角胶囊（方案二，现行）。
  - 加载状态三分（2026-10-27）：loading=骨架屏；loadError=失败态（"加载失败，点击重试"，点击重新请求）；两者皆否且列表空=真空态（"还没有求购"）。修复点：此前首次请求慢/失败（如 token 过期静默重登录拖长首载）时页面无任何反馈，用户点分类触发二次请求才见空态，误以为是"点全部才出现"。
  - 底部发布按钮样式（2026-10-27 第三版，用户要求专项重设计）：纯主色 #FF5A2E 胶囊（替代上版三段渐变）+ "+"图标带半透明白圆底（视觉锚点）+ 文字绝对居中（去 letter-spacing，修正字符间距导致的偏移）+ 同色系贴地柔影；操作栏容器改为"向上渐隐"背景（透明→页面底色），去白条感，按钮悬浮感更强。按压反馈：scale(.97) + 阴影收紧。

## 已知 Bug 修复记录

- **2026-10-27：注销账号不可用修复（前后端契约对齐 + 后端真正落地）**——现象：设置页点「注销账号」必定失败，后端返回 1001「请输入注销确认」。根因两条：① 前端 `api.del('/user/account')` 没传 `confirmText`，请求体为空，后端 `@Valid @RequestBody` 在进入业务逻辑前就拒绝；② 后端 `DELETE /user/account` 原本是占位实现，直接抛「注销功能即将开放」。修复：前端补传 `{ confirmText: '注销' }`，并在弹窗前加真登录守卫（游客点击不再触发静默 `doLogin` 后误注销真实账号）；后端按 A08 契约落地注销流程——依次校验进行中订单（1105）、未到账结算（1106）、处理中退款，通过后在售商品批量下架（商品行保留，供历史订单/退款回查）、`openid` 改写为 `del_{uid}_{uuid}` 释放唯一键、昵称→「已注销用户」、头像清空、手机号密文/哈希/后四位置 NULL、`status=2`，同时把当前 token 拉黑。前端成功后仍走 `clearAuth()` + `setSchool(null)` + 清本地缓存，回首页游客态。

- **2026-10-27：「登录后首页永远不加载商品（骨架/空白）」根因与修复**——`custom-tab-bar/index.js` 的 `syncUnread()` 内 `require('../../utils/request')` 路径错误：该组件位于 `miniprogram/custom-tab-bar/`，`../../` 会解析到项目根（模块不存在），require 抛 `can not find module` 同步异常并打断调用方 tab 页的 `onShow`，首页 `refresh()` 因此从未执行（nginx/后端日志均无 `/products` 请求，与"数据在、接口通、页面零请求"的现象吻合）。游客态（无 token）时 `syncUnread` 提前 return 走不到 require，故游客浏览一切正常，登录后才暴露。修复：路径改 `../utils/request` 并加注释；自查全项目无同类错误前缀。教训：**组件内 require 的相对深度按文件自身位置算**；tab 页 onShow 首行调用组件方法时，组件内同步异常会吞掉整个页面刷新流程，关键刷新逻辑宜放在守卫之后或组件方法内部静默容错。

## 功能下线记录

- **2026-10-27：商品详情页「聊一聊」按钮下线（用户决策：产品无聊天/私信功能）**——移除底部操作栏「聊一聊」（原 `favbtn-chat`，`onContactSeller` 走 `/products/{id}/contact` 拨号/复制微信号降级方案）。底部操作栏由「收藏 + 聊一聊 + 立即购买」精简为「收藏 + 立即购买」（卖家本人仍显示「管理我的商品」）。同步清理：`onContactSeller` 方法与 `.favbtn-chat` 样式、历史未用导入 `ensureAuth`、空描述文案中的「点底部聊一聊」引导（改为「卖家没有填写描述」）。注意：`/products/{id}/contact` 接口本身仍保留在后端（contact 契约），仅前端入口下线，后续若做站内聊天可直接复用。
- **2026-10-27：商品详情页间距收紧 + 画廊满宽**——① 根节点补 `page-flush`：此前根节点裸用全局 `.page`（自带左右 32rpx），画廊 swiper 被挤不满宽，现图片通到屏幕两缘；② 左右留白 32→24rpx：由 `.detail-body` 自控（page-flush 后全局留白失效），底部 20→16rpx；③ 卡片内边距 32→28rpx（`.pblock` / `.desc-card`，与全局 `.card` 口径对齐）；④ 相似闲置横滑区 `.simrow` 负 margin 同步 -24rpx（通边技巧随父容器留白联动）。
- **2026-10-27：详情页底栏两键微调**——收藏钮图标 42→40rpx、文字 20→22rpx、宽 104→96rpx；购买钮柔影透明度 .22→.18（更含蓄）；底栏左右内边距 32→24rpx 与正文 `.detail-body` 对齐（收藏钮左缘/购买钮右缘与卡片边缘齐平）。
- **2026-10-27：详情页描述卡去掉「发布者」行（用户决策）**——该行显示的是学校名（`p.school.name`），与页面顶部校名重复、语义冗余，删除。描述卡键值行保留「交付方式 / 交易地点（无地点整行隐藏）」。
- **2026-10-27：详情页卖家卡整块下线（用户决策）**——删除「头像 + 昵称 + 本校标签 + 学院/成交/楼栋 meta」卖家卡片及其跳卖家主页逻辑（`goSeller` / `buildSellerMeta` / `sellerMetaText` / avatar 重建）、wxss 卖家卡样式、骨架屏对应占位。描述卡成为主信息卡后的直接内容块。页面现状：画廊 → 价格标题卡 → 描述卡 → 举报 → 相似闲置 → 底栏。
