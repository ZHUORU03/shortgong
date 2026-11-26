# campus-market 校园集市 · 接口设计说明书 v1.1

| 项 | 内容 |
| --- | --- |
| 项目 | campus-market 校园集市（微信小程序 + 管理后台） |
| 阶段 | 阶段 5 · 页面与接口设计 |
| 版本 | v1.1（2026-10-25，第 7 章 9 项决策定稿；v1.0 为初稿） |
| 上游依据 | `00_产品方案说明书`、`01_需求规格说明书`（80 条 FR）、`03_系统架构设计说明书`、`05_数据库设计说明书` + `sql/schema.sql`(23 表) |
| 下游交付 | 阶段 6 编码（`mk-backend` Controller/DTO）、管理端 `api/`、小程序 `api/` 请求层 |
| 配套文件 | `openapi.yaml`（OpenAPI 3.0.3，可生成 Mock 与类型）、`verify_api.py`（契约自检） |

**v1.1 相对 v1.0 的变化**（决策见 §7）：

1. 买家侧服务费展示由"写死隐藏"改为**后台配置** `mk.fee.buyer.visible`（当前 `0`）。
2. `ct_user` 新增 `alert_enabled` / `agreement_version` / `agreement_time` 三列，提醒开关与协议同意**从 Redis 迁到数据库**。
3. 新增 5 个配置键（`data.sql` 37 → 42 条），补齐协议版本与协议地址的出处。
4. `PUT /subscriptions/settings` 删除 `wxEnabled`（无 UI 支撑）；`GET` 同路径返回免打扰时段与日上限。
5. 商品联系方式限额由代码常量改为 `mk.product.contact.daily.limit`。

**阅读方式**：§1 是全局约定（先读，约 5 分钟）；§3 是"点哪个按钮调哪个接口"的映射表（前端看这节）；§4 是逐接口契约（后端看这节）；§5 是 6 条关键链路时序（联调时看）。

---

## 0. 设计目标与不做什么

**目标**：让 23 页 UI 的每一个交互都能落到唯一确定的接口上，且**接口不能反过来推翻已定的数据模型**。

三条硬约束（来自上游，任何接口设计不得违反）：

1. **数据边界只来自 token**：`schoolId` 一律从 JWT 取，**任何接口都不接受前端传 `schoolId` 作为数据范围**（架构 §9.1 / QA-6）。跨校浏览的唯一合法路径是"切校 → 换 token"。
2. **金额只在服务端算**：客户端拿到的 `totalAmount` / `platformFee` / `settleAmount` 全是字符串快照，**前端不做任何加减乘除**（含格式化以外的运算）。
3. **单据状态机是唯一真相**：接口只表达"动作"（`cancel` / `confirm` / `agree`），不提供 `PUT /orders/...` 这类任意改状态的入口。

**不做**：不做 GraphQL、不做 BFF 聚合层、不做多版本共存（v1 命名只在路径不带版本号，未来真需要时再加 `/v2`）。理由：单校在售量千级、客户端只有一个，聚合与版本化都是纯成本。

---

## 1. 通用约定

### 1.1 基础路径与环境

| 项 | 值 |
| --- | --- |
| 小程序 API | `https://hyfastservice.com/mk/api` → 宿主 nginx `proxy_pass http://127.0.0.1:8082/api/` |
| 管理后台 API | 同域同前缀，路径以 `/admin` 开头 |
| 图片 | `https://hyfastservice.com/mk/upload/{yyyy}/{MM}/{dd}/{uuid}.jpg`（返回**相对路径**，见 1.9） |
| 微信回调 | 支付 `/payment/notify`、退款 `/payment/refund/notify`、转账 `/settlement/notify`、收款授权 `/payment/transfer-auth/notify`（不带 token） |
| 协议 | 仅 HTTPS，强制；HTTP 由 nginx 301 |

> 路径前缀 `/mk` 由 nginx 剥离后转发，**Spring Controller 里写的路径不含 `/mk`**，即 `@RequestMapping("/orders")` 对外是 `/mk/api/orders`。openapi.yaml 的 `servers.url` 已含 `/mk/api`，代码生成时注意去掉。

### 1.2 统一响应体

```json
{ "code": 0, "msg": "ok", "data": { }, "traceId": "3f9a1c2e8b7d4a10" }
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `code` | int | `0` 成功，其余为业务错误码（见 §1.4）。**判断成败只看 code，不看 HTTP status** |
| `msg` | string | 面向用户的文案，可直接 toast；技术细节不进 msg（进日志） |
| `data` | object/array/null | 业务数据，出错时为 `null` |
| `traceId` | string | 全链路 id，报障时用户可截屏，服务端用它 grep 日志 |

**HTTP status 只表达传输层语义**，与 `code` 解耦：

| status | 何时用 |
| --- | --- |
| 200 | 一切业务响应（含业务失败） |
| 401 | token 缺失/过期/验签失败（前端统一跳登录，不再重试） |
| 403 | token 有效但身份不符（如普通用户访问 `/admin/**`） |
| 413 | 上传超限（nginx 层先拦） |
| 429 | 网关/应用限流 |
| 500 | 未捕获异常（`code=1006`） |
| 502/504 | 网关层后端不可用 |

前端请求层统一伪代码：

```
若 status==401 → 清 token → 重新 wx.login（不弹 toast）
若 status==200 且 code==0 → 返回 data
若 status==200 且 code!=0 → throw BizError(code,msg)，由调用方决定 toast 还是就地展示
```

### 1.3 鉴权与身份

```
Authorization: Bearer eyJhbGciOiJIUzI1NiJ9...
```

| 项 | 约定 |
| --- | --- |
| 算法 | HS256，密钥 `MK_JWT_SECRET`（环境变量，不入库） |
| Payload | `{ "uid": 10023, "schoolId": 3, "scope": "user", "exp": 1793... }`；**不放 openid、不放手机号** |
| 有效期 | 7 天；**不做 refresh token**，过期即重新 `wx.login`（静默，用户无感） |
| 重新签发时机 | ① 首次登录 ② 切校（`schoolId` 变） ③ 绑定手机号后（补 `hasPhone` 声明） |
| 管理端 | 同一套 header，`scope="admin"` + `roleCode` + `dataScope`（`ALL` / `SCHOOL`）+ `adminSchoolId` |
| 白名单（免鉴权） | `POST /auth/login`、`GET /schools*`、`GET /categories`、三个微信回调、`GET /configs/public` |

**v1.2 游客浏览模型（2026-10-26 修订）**：

1. **启动不再静默登录**。游客 = 无 token 状态，可自由浏览学校列表、商品列表/搜索/详情、求购广场/详情、分类。
2. **游客的学校存在本地**（`wx.setStorageSync('mk_school')`），不经服务端。游客调浏览接口时把本地学校作为 `guestSchoolId` **query 参数**传给 P02/P03/W01/W09 四个接口；**带合法 token 时该参数被忽略，一律以 token 内的 schoolId 为准**（学校隔离不可被参数绕过；参数只对「无 token」请求生效）。
3. **写操作一律登录门**：购买/收藏/发布/发求购/看消息/看订单等，前端 `requireLogin` 跳登录页（微信一键登录），登录成功回原页自动继续原操作（`__afterLogin` 机制）。
4. 登录后首次选校走正常 `PUT /user/school`（重签 token）；游客期间选的学校在登录后沿用（登录成功前端检测本地学校与 token 不一致时调 A05 换校）。

**身份判定一律在服务端**。"是不是卖家""能不能看联系方式""这个订单归不归我"全部由后端用 `uid` 比对行数据，**不接受前端传 `role` 决定权限**（`role=BUY|SELL` 只作为列表查询的**筛选意图**，服务端仍以 `buyer_id/seller_id` 为最终条件）。

### 1.4 错误码表

五段式：`1xxx` 通用 / `2xxx` 内容域 / `3xxx` 交易域 / `4xxx`~`6xxx` 触达与 AI / `9xxx` 后台。**同一 code 的含义全局唯一，不复用、不改义**。

| code | 常量 | 用户文案（msg） | 触发场景 |
| --- | --- | --- | --- |
| 0 | `SUCCESS` | ok | — |
| 1001 | `PARAM_INVALID` | 参数有误，请检查后重试 | Bean Validation 失败，`data.errors` 带字段级明细 |
| 1002 | `UNAUTHORIZED` | 登录已失效，请重新进入 | token 缺失/过期（HTTP 401） |
| 1003 | `FORBIDDEN` | 无权进行该操作 | 非本人资源、越权访问（HTTP 403） |
| 1004 | `NOT_FOUND` | 内容不存在或已删除 | 通用兜底 |
| 1005 | `RATE_LIMITED` | 操作太快了，请稍后再试 | 应用级限流（HTTP 429） |
| 1006 | `SERVER_ERROR` | 系统繁忙，请稍后再试 | 未捕获异常（HTTP 500） |
| 1007 | `SCHOOL_NOT_SELECTED` | 请先选择学校 | `schoolId` 为空，前端跳 p01 |
| 1008 | `SCHOOL_MISMATCH` | 该商品属于其他学校 | 跨校下单，前端弹切校 |
| 1009 | `CONTENT_REJECTED` | 内容包含违规词：{words} | 机审命中，`data.words` 返回命中词 |
| 1010 | `IDEMPOTENT_REPLAY` | 已处理，请勿重复提交 | **不返回给用户**，仅日志内部标记 |
| 1101 | `LOGIN_CODE_INVALID` | 登录失败，请重新进入小程序 | `code2session` 失败/失效 |
| 1102 | `USER_BANNED` | 账号已被限制使用 | `ct_user.status=1` |
| 1103 | `PHONE_ALREADY_BOUND` | 该手机号已绑定其他账号 | `uk_phone_hash` 冲突（1062） |
| 1104 | `PHONE_DECRYPT_FAILED` | 手机号获取失败，请重试 | `getPhoneNumber` 解密失败 |
| 1105 | `ACCOUNT_HAS_ACTIVE_ORDER` | 有进行中的订单，暂不能注销 | 注销前置校验 |
| 1106 | `ACCOUNT_HAS_PENDING_SETTLE` | 有未到账的收入，暂不能注销 | 注销前置校验 |
| 1107 | `AGREEMENT_NOT_ACCEPTED` | 请先阅读并同意用户协议 | 首次登录未勾选（FR-603） |
| 1108 | `PHONE_REQUIRED` | 请先完成手机号授权 | v1.3 真用户门槛：发布/下单时未绑手机号（`phone_hash` 为空） |
| 1201 | `SCHOOL_DISABLED` | 该学校暂未开放 | `ct_school.status=1` |
| 2001 | `PRODUCT_NOT_FOUND` | 商品不存在或已下架 | 含逻辑删除 |
| 2002 | `PRODUCT_NOT_ON_SALE` | 商品已下架或已售出 | 非 `status=0` |
| 2003 | `PRODUCT_OWN` | 不能购买自己发布的商品 | `seller_id=uid` |
| 2004 | `PRODUCT_PRICE_CHANGED` | 价格已更新，请确认后重新提交 | 下单时 `price` 与快照不一致 |
| 2005 | `PRODUCT_PRICE_TOO_LOW` | 售价不能低于 ¥{min} | 低于动态下限（`data.minPrice`） |
| 2006 | `PRODUCT_EDIT_FORBIDDEN` | 当前状态不支持编辑 | 交易中/已售出/违规下架 |
| 2007 | `PRODUCT_DELETE_FORBIDDEN` | 有进行中的订单，不能删除 | `status in (2,3)` |
| 2008 | `PRODUCT_IMAGE_INVALID` | 请上传 1-9 张图片 | 数量/尺寸越界 |
| 2011 | `CATEGORY_NOT_FOUND` | 分类不存在或已停用 | — |
| 2101 | `FILE_TOO_LARGE` | 图片不能超过 5MB | — |
| 2102 | `FILE_TYPE_UNSUPPORTED` | 仅支持 jpg/png/webp | — |
| 2103 | `UPLOAD_FAILED` | 图片上传失败，请重试 | 落盘/压缩异常 |
| 3001 | `ORDER_NOT_FOUND` | 订单不存在 | — |
| 3002 | `ORDER_STATUS_ILLEGAL` | 订单状态已变化，请刷新 | 状态机不允许该动作（CAS 失败） |
| 3003 | `ORDER_PAY_EXPIRED` | 订单已超时关闭 | `trade_status=4` |
| 3004 | `ORDER_CONFLICT` | 该商品已被他人抢先下单 | `uk_product_active` 冲突（1062） |
| 3005 | `ORDER_LOCK_BUSY` | 下单人数较多，请稍后重试 | 行锁等待超时 |
| 3006 | `ORDER_NOT_PARTICIPANT` | 你不是该订单的参与方 | `uid` 既非买家也非卖家 |
| 3007 | `ORDER_PROOF_INVALID` | 请上传 1-3 张交付凭证 | — |
| 3008 | `ORDER_CONTACT_LOCKED` | 支付后才能查看对方联系方式 | 未 `pay_status=1` |
| 3101 | `PREPAY_FAILED` | 唤起支付失败，请重试 | 微信下单接口失败 |
| 3102 | `PAY_AMOUNT_MISMATCH` | 支付金额校验失败 | 回调金额 ≠ 订单金额（**告警**） |
| 3103 | `PAY_NOTIFY_INVALID` | — | 回调验签/解密失败（不回给用户） |
| 3104 | `PAY_CLOSED` | 订单已关闭 | 关单后仍发起支付 |
| 3201 | `REFUND_ALREADY_EXISTS` | 已有一笔退款处理中 | `uk_order_active` 冲突 |
| 3202 | `REFUND_STATUS_ILLEGAL` | 退款单状态已变化，请刷新 | 重复同意/驳回 |
| 3203 | `REFUND_NOT_ALLOWED` | 当前订单状态不支持退款 | 仅待交付/待确认 |
| 3204 | `REFUND_WX_FAILED` | 退款发起失败，已转人工处理 | 微信退款接口失败 |
| 3205 | `REFUND_SELLER_ONLY` | 仅卖家可处理该退款 | — |
| 3301 | `SETTLE_AMOUNT_TOO_LOW` | 结算金额过低，暂无法转账 | 应结 < ¥0.10 |
| 3302 | `SETTLE_NOT_ARRIVED` | 尚未到账，请稍后刷新 | 确认收款后查询未到账 |
| 3401 | `TRANSFER_AUTH_FAILED` | 收款授权发起失败，请重试 | 微信授权接口失败/未配置回调 |
| 3402 | `TRANSFER_AUTH_REQUIRED` | 请先完成收款授权 | 发布前强门槛未通过 |
| 3403 | `TRANSFER_AUTH_QUERY_FAILED` | 收款授权状态查询失败，请稍后重试 | 授权查单失败 |
| 4001 | `WANTED_NOT_FOUND` | 求购不存在 | — |
| 4002 | `WANTED_EXPIRED` | 该求购已失效 | 过期/关闭/已解决 |
| 4003 | `WANTED_CONTACT_LIMIT` | 今日查看联系方式次数已用完 | 每日 10 次（FR-803） |
| 4004 | `WANTED_STATUS_ILLEGAL` | 当前状态不支持该操作 | — |
| 4005 | `WANTED_BUDGET_INVALID` | 预算区间填写有误 | `max<=0` 或 `max<min` |
| 5001 | `MESSAGE_NOT_FOUND` | 消息不存在 | — |
| 5002 | `SUBSCRIPTION_LIMIT` | 订阅数量已达上限 | 关键词/分类各 ≤10 |
| 5003 | `SUBSCRIPTION_DUPLICATE` | 已订阅该条件 | `uk_user_type_target` 冲突（幂等返 0） |
| 5004 | `WX_QUOTA_EMPTY` | 订阅额度不足 | `ct_wx_quota.remain_cnt=0`（内部，不弹窗） |
| 6001 | `AI_DISABLED` | 智能填写暂不可用 | `mk.ai.enabled=0` |
| 6002 | `AI_DAILY_LIMIT` | 今日智能填写次数已用完 | 每日 20 次（FR-1004） |
| 6003 | `AI_IMAGE_REQUIRED` | 请先上传一张商品图 | 图生文前置 |
| 9001 | `ADMIN_LOGIN_FAILED` | 账号或密码错误 | — |
| 9002 | `ADMIN_LOCKED` | 密码错误次数过多，请 15 分钟后再试 | FR-701 |
| 9003 | `ADMIN_FORBIDDEN` | 无该功能权限 | RBAC 权限码不匹配 |
| 9004 | `CONFIG_KEY_NOT_FOUND` | 参数不存在 | 改配置时键不存在（**禁止新增**，见 §6.2） |

> **错误码纪律**：新增错误码必须同时在本文档与 `ErrorCode.java` 登记，且 `msg` 是可展示的中文。禁止把 `e.getMessage()` 透出给用户（会泄露 SQL 与表名）。

### 1.5 分页

C 端列表（信息流、订单、消息、求购、收藏、收入）**全部用游标分页**，不用 `page/offset`：

```
GET /products?cursor=eyJ0IjoiMjAyNi0xMC0yNSAxMDozMDowMCIsImkiOjEwMjR9&limit=20
→ { "list": [...], "nextCursor": "eyJ0IjoiLi4uIiwiaSI6MTAwMH0", "hasMore": true }
```

| 项 | 约定 |
| --- | --- |
| `cursor` | **不透明字符串**（base64 of `{t: 排序时间, i: id}`），前端只做原样回传，**禁止解析或拼接** |
| `limit` | 默认 20，上限 50；管理端列表默认 20 上限 100 |
| 结束 | `hasMore=false` 且 `nextCursor=null` |
| 排序键 | 商品流 `(rank_time, id) DESC`；订单 `(create_time, id) DESC`；消息 `(create_time, id) DESC` —— 与 `05_数据库设计说明书` 的索引一一对应，**改排序必须同时改索引** |
| 管理端 | 需显示总数与跳页，用 `page/pageSize`，响应带 `total`（`COUNT(*)` 走覆盖索引） |

**为什么游标**：`OFFSET 4000` 实测 2.4ms 且随页数线性恶化，而小程序是深度滚动场景；游标同时免疫"翻页期间有新数据插入导致的重复/漏项"。

### 1.6 时间、金额、枚举

| 类型 | 约定 | 反例（禁止） |
| --- | --- | --- |
| 金额 | `string`，两位小数，如 `"45.80"` | `45.8` / `45.800000001`（double 精度） |
| 时间 | `"yyyy-MM-dd HH:mm:ss"`，服务端东八区 | 毫秒时间戳、ISO 带 Z |
| 日期 | `"yyyy-MM-dd"` | — |
| 年龄/剩余时间 | 服务端算好的**秒数**：`payExpireInSec` / `autoConfirmInSec` | 前端用本地时钟减时间（手机时间可改） |
| ID | 商品/订单用**字符串**（`id` 为 BIGINT，避免 JS 精度丢失：超过 2^53 会截断） | 数字型 BIGINT |
| 布尔 | `true/false` | `0/1`（前后端不一致易错） |
| 空 | 明确 `null`，不返回 `""` 表示"无" | — |

枚举统一以**字符串**出现在 JSON 中，由服务端做 `code→label` 转换，前端只渲染 `label`（避免前端硬编码中文）：

| 枚举 | 取值 |
| --- | --- |
| `tradeStatus` | `WAIT_PAY` / `WAIT_DELIVER` / `WAIT_CONFIRM` / `FINISHED` / `CANCELED` / `REFUNDING` / `REFUNDED` |
| `productStatus` | `ON_SALE` / `OFF_SHELF` / `TRADING` / `SOLD` / `VIOLATED` / `DELETED` |
| `refundStatus` | `WAIT_SELLER` / `WAIT_ARBITRATE` / `REFUNDING` / `REFUNDED` / `REJECTED` / `WITHDRAWN` |
| `settleStatus` | `WAIT_TRANSFER` / `TRANSFERING` / `WAIT_CONFIRM` / `ARRIVED` / `RETRYING` / `MANUAL` / `EXPIRED` |
| `condLevel` | `NEW` / `LIKE_NEW` / `LIGHT_USED` / `HEAVY_USED` |
| `deliveryType` | `MEET` / `PICKUP` |
| `wantedStatus` | `ACTIVE` / `RESOLVED` / `EXPIRED` / `CLOSED` / `VIOLATED` |

### 1.7 幂等

| 操作 | 幂等键 | 服务端实现 | 重复请求返回 |
| --- | --- | --- | --- |
| 创建订单 | `(product_id, active_flag)` 唯一索引 | 直接 INSERT 捕 1062，**不先 SELECT** | `3004`；若同买家同商品已有未支付单，返回**该单**（`code=0`） |
| 支付回调 | `out_trade_no` | `UPDATE ct_payment SET status=1 WHERE status=0` 影响行数 0 即重复 | 200 SUCCESS（微信要求） |
| 发起支付 | `order_id` | 复用未过期 `prepay_id`，过期则刷新 | 新 `payParams` |
| 退款申请 | `(order_id, active_flag)` | INSERT 捕 1062 | `3201` |
| 退款执行 | `out_refund_no` | 微信侧幂等 + 本地状态 CAS | 首次结果 |
| 确认收货 | `trade_status` CAS | `UPDATE ... WHERE trade_status=2` | `3002` |
| 上传凭证 | `(order_id, url)` 唯一 | 已存在则跳过 | 首次结果 |
| 结算转账 | `out_bill_no` | 重试用同一单号 | 首次结果 |

**前端义务**：提交类按钮点击后立即 `disabled`，不依赖服务端去重（服务端是第二道闸，不是第一道）。

### 1.8 频控与配额

| 对象 | 限额 | 来源 | 超限返回 |
| --- | --- | --- | --- |
| 登录 | 单 IP 60 次/小时 | 代码常量 | `1005` |
| 发布商品 | 单用户 10 条/日 | `mk.product.daily.limit` | `1005` |
| 发布求购 | 单用户 5 条有效 + 20 次/日 | `mk.wanted.max.active` / 代码常量 | `1005` |
| 图片上传 | 单用户 100 张/日 | 代码常量 | `1005` |
| AI 生成 | 单用户 20 次/日 | `mk.ai.daily.limit` | `6002` |
| 商品联系方式查看 | 单用户 20 次/日 | `mk.product.contact.daily.limit` | `1005` |
| 求购联系方式查看 | 单用户 10 次/日 | `mk.wanted.contact.daily.limit` | `4003` |
| 订阅消息 | 单用户 3 条/日，22:00–08:00 不推 | `mk.alert.daily.limit` + `mk.alert.quiet.*` | 静默顺延（无接口错误） |

计数落 Redis（`mk:{uid}:{scene}:{yyyyMMdd}`，TTL 到次日 00:05）。**Redis 不可用时降级为"放行 + 日志"**，不因限流组件故障阻断交易（架构 §10.2）。

### 1.9 图片上传

```
POST /upload/image      Content-Type: multipart/form-data      field: file
→ { "url": "/mk/upload/2026/10/25/9f3c....jpg",
    "thumbUrl": "/mk/upload/2026/10/25/9f3c..._s.jpg",
    "width": 1080, "height": 1440, "size": 216834 }
```

- 服务端二次压缩：长边 ≤ 1080、质量 82；缩略图长边 ≤ 360（列表用）。**输出统一为 JPEG**
  （webp/png 都解码后重编码，PNG 透明区先铺白底——不铺就是黑块）。
- **按文件头判断真实格式**，不看扩展名；只接受 jpg/png/webp，**明确拒绝 SVG**（SVG 可内嵌
  `<script>`，按 image/svg+xml 渲染就是存储型 XSS）。
- **解码前先校验像素总数**（上限 2400 万）：5MB 的 PNG 可以解出 5 万×5 万，不拦就是 OOM 接口。
- 按 EXIF Orientation 转正：iPhone 竖拍的照片像素是横的，重编码会丢掉方向标记，不转正会全部躺倒。
- **返回相对路径**（`/mk/upload/...`），前端拼 `https://hyfastservice.com`；这样换域名/换 CDN 不用刷库。
- 按日期分目录；文件名为 UUID 前 12 位，不覆盖、不透传原始文件名（防路径穿越）。
- 单用户每日 100 张（代码常量，不做后台可配）。
- 上传与业务解耦：先传图拿 URL，提交商品时只传 URL 数组。**未提交的孤儿图**由每周日 03:00 的清理任务删除（>24h 且无引用）。

---

## 2. 模块与接口总览

| 模块 | 前缀 | 接口数 | 主责 |
| --- | --- | --- | --- |
| 认证与用户 | `/auth` `/user` | 9 | 微信登录、切校、资料、注销 |
| 学校 | `/schools` | 3 | 选校、搜索、定位推荐 |
| 商品 | `/products` `/categories` `/favorites` | 15 | 发布、编辑、上下架、详情、搜索、收藏、分享 |
| 上传 | `/upload` | 1 | 图片 |
| 订单 | `/orders` | 11 | 下单、列表、详情、取消、凭证、确认收货 |
| 支付 | `/payment` | 3 | 预支付、主动查单、回调 |
| 退款 | `/refunds` | 5 | 申请、同意、拒绝、撤回、详情 |
| 结算 | `/settlements` | 4 | 收入列表、汇总、确认收款、回调 |
| 收款授权 | `/transfer-auth` `/payment/transfer-auth/notify` | 4 | 免确认收款授权：发起、查询、重置、回调 |
| 求购 | `/wanted` | 9 | 发布、广场、详情、联系、解决、关闭、重发 |
| 消息与提醒 | `/messages` `/subscriptions` | 10 | 消息中心、订阅、额度上报 |
| AI | `/ai` | 3 | 图生文、价格参考、额度 |
| 公共配置 | `/configs` | 1 | 客服、协议、开关下发 |
| 后台 | `/admin` | 41 | 9 个菜单 + 登录 + 日志 |

合计 **115 个操作**（后台 41 条在 §4.12 用表格压缩表达，C 端 74 条逐条给请求/响应）。路径条目 102 条（部分路径一个 URL 承载多个方法）。

---

## 3. 页面 → 接口映射

> 这是给前端开发的对照表。**任何页面的网络请求都必须出现在本表里**；本表没有的请求说明设计漏了，先补文档再写码。

| 页面 | 文件 | 进入时必调 | 交互触发 | 关联 FR |
| --- | --- | --- | --- | --- |
| P01 选校 | `p01-school-select.html` | `GET /schools`（分组+热门） | 搜索框 → `GET /schools?kw=`；点定位横幅 → `GET /schools/nearby`；点学校 → `PUT /user/school`（换 token） | FR-102/103/104/105 |
| P02 首页 | `p02-home.html` | `GET /products`、`GET /categories`、`GET /wanted/new-count` | 上滑 → `GET /products?cursor=`；下拉 → 重取首屏；点分类 → P03 | FR-301/302 |
| P03 分类 | `p03-category.html` | `GET /categories`、`GET /products?categoryId=` | 切分类/排序/筛选 → 重取（重置 cursor） | FR-302/304 |
| P04 搜索结果 | `p04-search.html` | `GET /products/search?kw=` | 上滑翻页；改排序/筛选 → `GET /products/search?kw=&sort=`；无结果 → 跳 P21（带 kw） | FR-303/304 |
| P04b 搜索空态 | `p04b-search-idle.html` | 无（历史读本地缓存） | 点历史词 → P04；点推荐分类 → P03 | FR-303 |
| P05 商品详情 | `p05-product-detail.html` | `GET /products/{id}`、`GET /ai/price-reference` | 收藏 → `POST/DELETE /products/{id}/favorite`；分享 → `POST /products/{id}/share`；立即购买 → P06 | FR-207/210/905/1002 |
| P06 确认订单 | `p06-order-confirm.html` | `GET /orders/confirm-info?productId=` | 提交 → `POST /orders` → 唤起支付；跨校 → 弹窗后 `PUT /user/school` | FR-401/402/403/305 |
| P07 支付成功 | `p07-pay-success.html` | `GET /orders/{orderNo}/pay-status` | 查看订单 → P09；回首页 | FR-404 |
| P07b 支付失败 | `p07b-pay-fail.html` | `GET /orders/{orderNo}/pay-status` | 重新支付 → `POST /orders/{orderNo}/prepay` | FR-403 |
| P08 我的订单 | `p08-my-orders.html` | `GET /orders?role=BUY`（或 `SELL`）`&status=` | 切 Tab/筛选 → 重取；点卡片 → P09/P10 | FR-415 |
| P09 买家订单详情 | `p09-order-detail-buyer.html` | `GET /orders/{orderNo}` | 取消 → `POST /orders/{orderNo}/cancel`；确认收货 → `POST /orders/{orderNo}/confirm`；申请退款 → P12 | FR-406/408/416 |
| P10 卖家订单详情 | `p10-order-detail-seller.html` | `GET /orders/{orderNo}` | 上传凭证 → P11；处理退款 → `POST /refunds/{refundNo}/agree`（或 `reject`） | FR-407/413/416 |
| P11 上传凭证 | `p11-upload-proof.html` | 无 | 选图 → `POST /upload/image`（逐张）；提交 → `POST /orders/{orderNo}/proof` | FR-407 |
| P12 申请退款 | `p12-refund-apply.html` | `GET /orders/{orderNo}`（校验可退） | 选图 → `POST /upload/image`；提交 → `POST /orders/{orderNo}/refunds` | FR-412 |
| P13 发布闲置 | `p13-publish.html` | `GET /categories`、`GET /ai/quota` | 选图 → `POST /upload/image`；AI 帮我写 → `POST /ai/publish-suggest`；发布 → `POST /products`；编辑态 → `PUT /products/{id}` | FR-201/202/203/1001/1003/1004 |
| P14 我的发布 | `p14-my-listings.html` | `GET /products/mine?status=` | 上下架 → `POST /products/{id}/on-shelf` 或 `off-shelf`；删除 → `DELETE /products/{id}`；编辑 → P13 | FR-205/206/208 |
| P15 消息中心 | `p15-messages.html` | `GET /messages?type=`、`GET /messages/unread-count` | 进入详情 → `POST /messages/{id}/read`；全部已读 → `POST /messages/read-all` | FR-501/502/503/907 |
| P16 我的 | `p16-profile.html` | `GET /user/overview`、`GET /user/me` | 切校 → P01；各入口跳转 | FR-106/601 |
| P17 我的收入 | `p17-my-income.html` | `GET /settlements`、`GET /settlements/summary` | 去确认收款 → 跳微信确认页 → `POST /settlements/{billNo}/sync` | FR-107/411/417 |
| P18 我的收藏 | `p18-favorites.html` | `GET /favorites` | 取消收藏 → `DELETE /products/{id}/favorite`；点卡片 → P05（失效置灰不跳） | FR-210/903 |
| P19 设置 | `p19-settings.html` | `GET /configs/public`、`GET /user/me` | 切校 → P01；提醒设置 → P23；注销 → `DELETE /user/account`；退出 → `POST /user/logout` | FR-602/108 |
| P20 求购广场 | `p20-wanted.html` | `GET /wanted?categoryId=` | 上滑翻页；点卡片 → P22；发布 → P21 | FR-802 |
| P21 发布求购 | `p21-publish-wanted.html` | `GET /categories` | 提交 → `POST /wanted`；从 P04 带入 kw、从 P22 带入分类与预算 | FR-801/806 |
| P22 求购详情 | `p22-wanted-detail.html` | `GET /wanted/{id}` | 我有去发布 → P13（预填）；联系 TA → `POST /wanted/{id}/contact`；标记已解决 → `POST /wanted/{id}/resolve`；重新发布 → `POST /wanted/{id}/republish` | FR-803/804/805 |
| P23 提醒设置 | `p23-alert-settings.html` | `GET /subscriptions`、`GET /subscriptions/settings` | 总开关 → `PUT /subscriptions/settings`；加/删关键词与分类 → `POST /subscriptions`、`DELETE /subscriptions/{id}`；订阅消息授权 → `POST /subscriptions/wx-quota` | FR-901/904 |
| P24 状态页 | `p24-states.html` | 无（纯组件） | 401 → 重新登录；空态/错误态复用各接口 `code` 与 `msg` | — |

**未在 UI 上出现但必须存在的接口**（否则功能不可用，编码时别漏）：

1. `GET /orders/confirm-info` —— P06 需要"最近一次联系人 + 商品实时价格"，不能靠 P05 带参数跳转（用户可能停留很久，价格已变）。
2. `POST /orders/{orderNo}/prepay` —— P07b 重试支付；不能靠"重新下单"（会因 `3004` 失败）。
3. `POST /subscriptions/wx-quota` —— 一次性订阅额度必须由前端在授权成功后**回报**，后端无法感知用户在微信弹窗点了允许。
4. `GET /configs/public` —— 客服电话/邮箱、协议链接、服务费展示开关（后台可配，硬编码会返工）。
5. `POST /orders/{orderNo}/view-contact` —— 联系方式"支付后可见"是**服务端授权**，前端不能拿详情里没返回的字段自己拼（见 §4.5 说明）。

---

## 4. 接口详述

编号规则：`API-<模块缩写><序号>`。每条给出：鉴权、对应 FR、请求、响应、主要错误码。**未列出的字段一律不返回**（不做"顺手多给两个字段"，防止前端依赖未定义契约）。

### 4.1 认证与用户

#### API-A01 微信登录
`POST /auth/login` · 免鉴权 · FR-101/603

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `code` | string | 是 | `wx.login` 返回 code，5 分钟内有效且只能换一次 |
| `agreementAccepted` | bool | 是 | 是否已勾选协议；`false` 直接返回 `1107`，不建号 |

```json
{ "token": "eyJhbGci...", "expiresIn": 604800,
  "user": { "id": "10023", "nickname": "安静的柠檬", "avatar": "", "hasPhone": false, "schoolId": null, "schoolName": null },
  "needSchool": true }
```

要点：
- **昵称自动生成**（2026-10-27）：微信已收回 `wx.getUserProfile`，无法静默获取真实微信昵称。首登建号时服务端随机生成「形容词+名词」昵称（如「安静的柠檬」）；既有账号昵称为空时，登录自动补齐并落库。用户后续可通过 `PUT /user/profile` 覆盖。
- `uk_openid` 冲突时**不做登录失败**，而是读到既有行继续签发（并发首登场景）。
- `needSchool=true` 时前端跳 P01；`schoolId` 已进 token，但**未选校的 token 仍签发**（`schoolId=null`），否则选校接口本身无法鉴权。
- 不在这里要手机号（FR-101 明确"不强制"）。
- `agreementAccepted=true` 时**同事务**写 `ct_user.agreement_version`（取 `mk.site.agreement.version`）与 `agreement_time=NOW()`，与 `POST /user/agreement` 共用同一个 `UserService.acceptAgreement()`，**不允许写两份逻辑**——协议留痕只留一处代码，出问题才好查。

错误：`1101` `1102` `1107`

#### API-A02 绑定手机号
`POST /auth/phone` · 需登录 · FR-401/416

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `code` | string | 是 | `getPhoneNumber` 的 `code`（新版手机号快速验证，非加密串） |

```json
{ "phoneTail": "8000", "token": "eyJhbGci..." }
```

- 服务端用 `code` 换手机号 → AES-256-GCM 加密存 `phone_cipher`，SHA-256(phone+`MK_PHONE_PEPPER`) 存 `phone_hash`，后 4 位存 `phone_tail`。**明文只在内存中存在一次，不落日志。**
- 返回新 token（补 `hasPhone` 声明），避免前端再用旧 token 判权限。
- ⚠️ `MK_PHONE_PEPPER` 一旦更换全部 `phone_hash` 失效，**不做轮换工具**（见 §7 待确认 3）。

错误：`1103` `1104`

#### API-A03 当前用户
`GET /user/me` · 需登录

```json
{ "id": "10023", "nickname": "小鱼", "avatar": "/mk/upload/...", "phoneTail": "8000",
  "school": { "id": 3, "name": "浙江大学", "shortName": "浙大" },
  "hasPhone": true, "createdAt": "2026-09-01 10:00:00", "soldCount": 12 }
```

`soldCount` = 已完成卖出单数（详情页"成交 N 单"用，服务端读 `ct_order` 计数，不冗余存用户表）。

#### API-A04 更新资料
`PUT /user/profile` · 需登录 · FR-106

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `nickname` | string | 否 | 2-20 字，空则回落"校园用户" |
| `avatar` | string | 否 | 必须是本系统上传返回的 URL（防外链） |

校验：`avatar` 前缀必须为 `/mk/upload/`，否则 `1001`。

#### API-A05 切换学校
`PUT /user/school` · 需登录 · FR-105

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `schoolId` | int | 是 | 必须是 `status=0` 的学校 |

```json
{ "token": "eyJ...新token", "school": { "id": 3, "name": "浙江大学", "shortName": "浙大" },
  "hasActiveOrder": true, "tip": "你有 1 个进行中的订单，不受切校影响" }
```

- 换校必须**重新签发 token**（`schoolId` 在 payload 里）。
- `hasActiveOrder` 用于 P01 的提示文案（FR-105），不阻断切校。
- 切校后服务端主动失效该校首页缓存键（`mk:feed:{schoolId}:*`）。

错误：`1201`

#### API-A06 我的页面汇总
`GET /user/overview` · 需登录 · FR-601

```json
{ "boughtCount": 3, "soldCount": 12, "publishedCount": 5, "pendingSettleAmount": "88.60",
  "unreadMessageCount": 2, "wantedActiveCount": 1 }
```

一次请求打完 4 个数据卡 + 红点，**避免首页发 5 个请求**（这一个是明确的聚合点，属于页面级需求，不是 BFF）。

#### API-A07 退出登录
`POST /user/logout` · 需登录

无请求体；服务端把 token 的 `jti` 写入 Redis 黑名单（TTL = 剩余有效期）。**不做服务端会话表**。

#### API-A08 注销账号
`DELETE /user/account` · 需登录 · FR-108

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `confirmText` | string | 是 | 必须等于 `"注销"`，二次确认 |

前置校验（任一命中即拒绝）：进行中订单（`trade_status in 0,1,2,5`）、未到账结算（`status in 0,1,2,4`）、处理中退款。

注销动作：`openid` 改写为 `del_{id}_{uuid}`（释放唯一键）、昵称→"已注销用户"、头像清空、`phone_cipher/phone_hash/phone_tail` 置 NULL、`status=2`；在售商品（`status=0`）批量下架为 `status=1`；**订单与商品行保留**（法定留存，且对方订单详情要能显示历史）。

错误：`1105` `1106`

#### API-A09 同意协议
`POST /user/agreement` · 需登录 · FR-603

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `version` | string | 是 | 协议版本号，与 `configs/public` 返回的 `agreementVersion` 一致；不一致返回 `1001`（防前端缓存旧版本） |

```json
{ "agreementVersion": "v1.0", "agreedAt": "2026-10-25 20:31:55" }
```

落库：`UPDATE ct_user SET agreement_version=?, agreement_time=NOW() WHERE id=?`。

**为什么最终落库而不是 Redis**（v1.1 决策 D16）：

- 协议同意是**合规留痕**，要能举证"某用户在某个时间同意了哪个版本"。Redis 是缓存，清库/淘汰/换实例都会丢，丢了就无法证明用户同意过。
- 判定逻辑只比 `ct_user.agreement_version = mk.site.agreement.version`：不相等（含空串）即需重新同意。**不存"是否同意"布尔值**——布尔值在协议升版时必须批量刷新，必然会漏。
- `ct_config` 改版本号后，老用户下次进小程序弹协议；已同意新版本的用户不再打扰。改版本不需要发版、不需要跑 SQL。

### 4.2 学校

#### API-S01 学校列表
`GET /schools` · 免鉴权 · FR-103

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `kw` | string | 否 | 匹配 `name/short_name/pinyin`，≤20 字 |
| `province` | string | 否 | 省份筛选 |

```json
{ "groups": [ { "letter": "Z", "schools": [ { "id": 3, "name": "浙江大学", "shortName": "浙大", "city": "杭州", "isHot": true } ] } ],
  "hot": [ { "id": 3, "name": "浙江大学", "shortName": "浙大" } ],
  "total": 22 }
```

- 只返回 `status=0`；`groups` 按 `pinyin` 首字母分组，`hot` 取 `is_hot=1` 按 `sort`。
- 缓存 10 分钟（`mk:schools:list`），后台改学校后主动删键。

#### API-S02 定位推荐
`GET /schools/nearby` · 免鉴权 · FR-104

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `lat` `lng` | double | 是 | 用户授权后的坐标；拒绝授权则不调此接口 |

```json
{ "matched": true, "school": { "id": 3, "name": "浙江大学", "shortName": "浙大" }, "distanceKm": 1.2 }
```

- **只给建议，不自动选校**（`matched=true` 也需用户点击才调 `PUT /user/school`）。
- 匹配策略：`ct_school.city` 与逆地理城市一致 → 取 `is_hot` 优先；多所命中取 `sort` 最小。

#### API-S03 学校详情
`GET /schools/{id}` · 免鉴权

返回 `{ id, name, shortName, province, city, onSaleCount }`。`onSaleCount` 用于切校弹窗"该校在售 N 件"。

### 4.3 商品

#### API-P01 分类列表
`GET /categories` · 免鉴权 · FR-302

```json
{ "list": [ { "id": 1, "name": "教材书籍", "icon": "book", "onSaleCount": 128 } ] }
```

只返回 `status=0`；`onSaleCount` 按 token 的 `schoolId` 统计（未选校时为 0）。缓存 5 分钟，键含 `schoolId`。

#### API-P02 商品列表（首页/分类）
`GET /products` · 免鉴权（有 token 则个性化） · FR-301/302/304

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `categoryId` | int | 否 | 空=全部 |
| `sort` | enum | 否 | `NEW`（默认，按 `rank_time`）/`PRICE_ASC`/`PRICE_DESC` |
| `priceMin` `priceMax` | string | 否 | 元，两位小数；快捷区间由前端映射为此两参数 |
| `condLevels` | string | 否 | 逗号分隔，如 `NEW,LIKE_NEW` |
| `cursor` `limit` | string/int | 否 | §1.5 |
| `guestSchoolId` | int | 否 | **v1.2 游客参数**：仅无 token 时生效，指定浏览的学校；带 token 时忽略（以 token 为准） |

```json
{ "list": [ { "id": "1024", "title": "考研数学复习全书", "price": "45.00", "origPrice": "89.00",
    "cover": "/mk/upload/2026/10/25/a.jpg", "condLevel": "LIKE_NEW", "condText": "几乎全新",
    "schoolId": 3, "isFavorite": false, "rankTime": "2026-10-25 18:20:00" } ],
  "nextCursor": "eyJ0Ijoi...", "hasMore": true }
```

- 强制 `status=0` + 学校范围：**登录用户取 token.schoolId；游客取 `guestSchoolId` query 参数**（v1.2，无 token 时），两者都无则仍返回 `1007`。
- `isFavorite` 仅在带 token 时返回（批量查 `ct_favorite` 一次 `IN`，不 N+1）。
- `PRICE_DESC` 排序走 `(school_id,status,rank_time)` 索引会 filesort → 见 §6.1 偏差 4。

#### API-P03 搜索
`GET /products/search` · 免鉴权 · FR-303/304

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `kw` | string | 是 | 1-50 字；服务端过滤纯符号；`%` `_` 转义 |
| 其余 | — | 否 | 同 P02（`cursor/sort/priceMin/priceMax/condLevels`，含 v1.2 游客 `schoolId` 参数） |

响应同 P02，额外带：

```json
{ "kw": "数学", "total": 17, "suggestWanted": true }
```

`suggestWanted=true`（无结果时）→ 前端展示"发布求购"入口并带 `kw`。搜索历史**存本地**（`wx.setStorageSync`），不上服务端（FR-303 明确"本地 10 条"）。

#### API-P04 商品详情
`GET /products/{id}` · 免鉴权（跨校可看） · FR-207/209/305

```json
{ "id": "1024", "title": "考研数学复习全书", "description": "...", "price": "45.00",
  "origPrice": "89.00", "condLevel": "LIKE_NEW", "condText": "几乎全新",
  "categoryId": 1, "categoryName": "教材书籍",
  "images": [ { "url": "/mk/upload/.../a.jpg", "thumbUrl": ".../a_s.jpg", "width": 1080, "height": 1440 } ],
  "deliveryType": "MEET", "meetPlace": "紫金港校区图书馆西门",
  "status": "ON_SALE", "statusText": "在售",
  "viewCount": 128, "favoriteCount": 6, "isFavorite": false, "isOwner": false,
  "school": { "id": 3, "name": "浙江大学", "shortName": "浙大" },
  "crossSchool": false,
  "seller": { "id": "10023", "nickname": "小鱼", "avatar": "/mk/upload/...", "schoolName": "浙江大学", "joinedAt": "2026-09-01", "soldCount": 12 },
  "publishedAt": "2026-10-25 18:20:00",
  "buyBlockedReason": null }
```

关键规则：
- **`crossSchool` 由服务端判定**（`product.school_id != token.schoolId`），前端据此显示横幅与切校弹窗（FR-305）。
- `status != ON_SALE` 时 `buyBlockedReason` 给出原因（"已售出"/"已下架"），前端禁用按钮。
- **不返回联系方式明文**。联系方式通过 `POST /orders` 之后的订单详情接口给（支付后），或详情页"联系卖家"走 `GET /products/{id}/contact`（见 P05，需登录 + 频控）。
- UV 统计：服务端写 Redis `mk:pv:{pid}:{uid}`（TTL 30min）去重，命中则异步 `+1`；**不阻塞响应**（FR-209）。
- 已删除/违规：返回 `2001`（前端展示"商品已下架或删除"）。

#### API-P05 查看卖家联系方式
`GET /products/{id}/contact` · 需登录 · FR-207

```json
{ "phone": "13800138000", "wechat": "fish_2026", "qq": "" }
```

- 这是**唯一**能拿到商品联系方式的接口，频控：单用户 20 次/日（比求购宽松，因为详情页是高频页）。
- 不返回给卖家自己（`2003`）；商品失效返回 `2001`。
- 每次调用记 `1005` 计数键 `mk:contact:{uid}:{yyyyMMdd}`。

#### API-P06 收藏 / 取消收藏
`POST /products/{id}/favorite` · `DELETE /products/{id}/favorite` · 需登录 · FR-210/903

```json
{ "isFavorite": true, "favoriteCount": 7 }
```

- 重复收藏幂等（`uk_user_product` 冲突视为成功），返回当前状态。
- 收藏时写 `price_on_favorite = 当前价`（降价提醒基准）。
- 取消收藏同时**退订该商品的降价提醒**（同一行数据，删行即退订）。

#### API-P07 我的收藏
`GET /favorites` · 需登录 · FR-210

```json
{ "list": [ { "productId": "1024", "title": "...", "price": "39.00",
    "priceOnFavorite": "45.00", "cover": "/mk/upload/...", "status": "ON_SALE",
    "invalid": false, "invalidReason": null, "favoritedAt": "2026-10-20 10:00:00" } ],
  "nextCursor": null, "hasMore": false }
```

`invalid=true`（下架/售出/删除）时前端置灰不跳转（FR-210）。

#### API-P08 分享记录（曝光加权）
`POST /products/{id}/share` · 需登录 · FR-905/906

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `channel` | enum | 是 | `FRIEND` / `TIMELINE` / `COPY_LINK` |

```json
{ "boosted": true, "boostUntil": "2026-10-26 20:30:00", "remainTodayCount": 2 }
```

- 加权规则（**v1.1 修订**，早期草稿里的 `now + 2h` 已作废）：
  `rank_time = LEAST(create_time + mk.share.boost.cap.hours, GREATEST(rank_time, NOW()) + mk.share.boost.hours)`
  —— `GREATEST(rank_time, NOW())` 防止重复分享把时间往回拨（否则第二次分享反而降权）；
  `LEAST(create_time + cap)` 是累计上限，防长期霸榜。默认 `boost=24h` / `cap=48h`，与 PRD D 方案
  「分享成功可获 24h 加权曝光」一致。**不承诺具体位置**（文案规避）。
- 限次：**同一商品仅加权一次**（PRD D 方案原文"同一商品仅 1 次"，不是每天一次——否则卖家找几个
  同学各分享一次就等于买到置顶）、同一用户每日 `mk.share.daily.limit`（默认 3）次。
  超限返回 `boosted=false` + `code=0`（**不报错**，用户感知为"已分享"）；仍会写一条
  `ct_product_share` 记录供埋点，但不改 `rank_time`。
- 分享行为**不改变商品状态**（FR-906）。

#### API-P09 发布商品
`POST /products` · 需登录 · FR-201/202/203

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `title` | string | 是 | 2-40 字 |
| `description` | string | 是 | 10-1000 字 |
| `categoryId` | int | 是 | 启用分类 |
| `condLevel` | enum | 是 | 4 档 |
| `price` | string | 是 | > 0 且 ≥ 动态下限（`PRODUCT_PRICE_TOO_LOW` 带 `minPrice`） |
| `origPrice` | string | 否 | 仅当 > `price` 才展示（服务端不拒绝，展示时判断） |
| `images` | string[] | 是 | 1-9 个 URL，首图为封面 |
| `deliveryType` | enum | 是 | `MEET` / `PICKUP` |
| `meetPlace` | string | 条件 | `MEET` 必填 ≤50 字 |
| `contact` | object | 是 | `{ "phone": "...", "wechat": "...", "qq": "..." }` 至少 1 项 |
| `aiGenerated` | bool | 否 | 标记内容来源（仅埋点，不影响审核） |

```json
{ "id": "1024", "status": "ON_SALE", "rankTime": "2026-10-25 20:35:00" }
```

- 机审同步执行（敏感词 + 违禁品）；命中返回 `1009` + `data.words`，**不建商品**。
- `schoolId` **取自 token**，请求体不接受该字段（传了也忽略）。
- 事务内：插商品 → 插图片 → 若 `deliveryType=MEET` 校验地点非空。发布成功后**异步**触发：`WantedFacade.matchOnPublish()`（求购命中）+ `AlertFacade.onProductPublished()`（上新提醒）+ 分享加权初始化。
- 下限校验必须在下单前也做一次（防御后台改配置导致历史商品价格低于新下限）。

错误：`1001` `1007` `1009` `2005` `2008` `2011`

#### API-P10 编辑商品
`PUT /products/{id}` · 需登录（仅卖家） · FR-204

请求体同 P09（`images` 全量覆盖，缺省视为不变）。规则：
- 仅 `ON_SALE` / `OFF_SHELF` 可编辑，否则 `2006`。
- 编辑后**重新机审**；命中则 `1009` 且保持原内容（事务回滚）。
- 改价写 `rank_time` 不变（避免刷排名），但更新 `favorite.alert_base_price` 基准逻辑在提醒任务里按"上次提醒价"比较，不受影响。

#### API-P11 上架 / 下架
`POST /products/{id}/on-shelf` · `POST /products/{id}/off-shelf` · 需登录（仅卖家） · FR-205

```json
{ "status": "OFF_SHELF", "statusText": "已下架" }
```

- 上架：`OFF_SHELF → ON_SALE`，需重新机审（命中 `1009`）；同时刷新 `onsale_time` 与 `rank_time`。
- 下架：`ON_SALE → OFF_SHELF`；`TRADING`/`SOLD` 不可下架（`3002`）。
- 状态用 CAS：`UPDATE ... WHERE id=? AND seller_id=? AND status=?`，影响 0 行返回 `3002`。

#### API-P12 删除商品
`DELETE /products/{id}` · 需登录（仅卖家） · FR-206

逻辑删除（`status=5`）。`TRADING`/`SOLD` 拒绝（`2007`，需先处理订单）。收藏用户列表显示"已失效"。

#### API-P13 我的发布
`GET /products/mine` · 需登录 · FR-208

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `status` | enum | 否 | `ON_SALE`/`OFF_SHELF`/`TRADING`/`SOLD`，空=全部（不含 DELETED） |
| `cursor` `limit` | — | 否 | — |

```json
{ "list": [ { "id": "1024", "title": "...", "price": "45.00", "cover": "...", "status": "TRADING",
    "statusText": "交易中", "viewCount": 128, "favoriteCount": 6,
    "actions": ["VIEW_ORDER"], "orderNo": "CM20261025203155000007" } ],
  "counts": { "ON_SALE": 3, "OFF_SHELF": 1, "TRADING": 1, "SOLD": 8 }, "nextCursor": null, "hasMore": false }
```

`actions` 由服务端算，前端只按字符串渲染按钮，**不再判断状态机**。取值与状态的对应（v1.1 修订，
早期示例里 `TRADING` 给了 `OFF_SHELF`，与 P11「交易中不可下架」矛盾，以状态机为准）：

| status | actions |
| --- | --- |
| `ON_SALE` | `EDIT` `OFF_SHELF` `SHARE` |
| `OFF_SHELF` | `EDIT` `ON_SHELF` `DELETE` |
| `TRADING` | `VIEW_ORDER`（并带 `orderNo` 供跳订单） |
| `SOLD` | `VIEW_ORDER` |
| `VIOLATED` | 空数组 |

`counts` 的**四个键恒定存在**（没有的给 `0`），前端 tab 角标直接读，不用判空。

### 4.4 上传

#### API-U01 上传图片
`POST /upload/image` · 需登录 · FR-202

`multipart/form-data`，字段 `file`；≤5MB；jpg/png/webp；服务端压缩至长边 1080 + 生成 360 缩略图。

```json
{ "url": "/mk/upload/2026/10/25/9f3c1a.jpg", "thumbUrl": "/mk/upload/2026/10/25/9f3c1a_s.jpg",
  "width": 1080, "height": 1440, "size": 216834 }
```

- 校验真实文件头（magic number），不看扩展名；拒绝 SVG（XSS 风险）。
- 落盘路径 `/data/mk/upload/{yyyy}/{MM}/{dd}/`；同名冲突用 UUID。
- 上传成功**不代表已使用**，孤儿图由周日清理任务处理。

错误：`2101` `2102` `2103` `1005`

### 4.5 订单

> **视角约定**：同一批接口服务买卖双方，`role` 由服务端按 `uid` 推导，前端只传"意图"（列表查询时的 `role` 参数）。响应中的 `role` 字段是服务端结论。

#### API-O01 确认订单页信息
`GET /orders/confirm-info` · 需登录 · FR-401

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `productId` | string | 是 | — |

```json
{ "product": { "id": "1024", "title": "...", "cover": "...", "condLevel": "LIKE_NEW", "condText": "几乎全新", "price": "45.00" },
  "defaultContact": { "name": "张三", "phone": "13800138000" },
  "deliveryType": "MEET", "meetPlace": "紫金港校区图书馆西门",
  "payExpireMinutes": 30,
  "totalAmount": "45.00" }
```

- `defaultContact` 取该用户最近一笔订单的联系人（无则空对象，前端让用户填）。
- **不下单就锁价**：这里返回的价格仅用于展示，最终以下单时刻为准（`2004` 处理变化）。
- 买家视角**默认不含服务费**（`mk.fee.buyer.visible=0`，当前值）：`totalAmount` 即买家实付。后台改成 `1` 后本接口仍只返回 `totalAmount`（确认页只有一行"实付"），服务费明细只在订单详情出现——**确认页不放明细是有意的，减少下单前的犹豫点**。

错误：`2001` `2002` `2003` `1007` `1008`

#### API-O02 创建订单
`POST /orders` · 需登录 · FR-402/403

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `productId` | string | 是 | — |
| `contactName` | string | 是 | 2-20 字 |
| `phone` | string | 是 | 11 位大陆手机号 |
| `deliveryType` | enum | 是 | `MEET`/`PICKUP` |
| `meetPlace` | string | 条件 | `MEET` 必填 ≤50 字 |
| `remark` | string | 否 | ≤100 字 |
| `expectedPrice` | string | 是 | 页面展示价，用于价格变更校验 |

```json
{ "orderId": "1099", "orderNo": "CM20261025203155000007", "tradeStatus": "WAIT_PAY",
  "totalAmount": "45.00",
  "payExpireAt": "2026-10-25 21:01:55", "payExpireInSec": 1798,
  "payParams": { "timeStamp": "1793000000", "nonceStr": "a1b2c3", "package": "prepay_id=wx25...",
                 "signType": "RSA", "paySign": "MEUCIQ..." },
  "payParamsError": null }
```

**服务端事务顺序**（与架构 §5.1 一致，务必按此实现）：

1. `SELECT ... FROM ct_product WHERE id=?`（仅取价格与状态，**不加锁**）；
2. 校验：存在、`status=0`、`seller_id != uid`、`school_id = token.schoolId`、`price = expectedPrice`、`settle_amount ≥ 0.10`；
3. 算费：`platformFee = PlatformFeeCalculator.calc(price)`，`settleAmount = price - fee`；
4. `INSERT ct_order`（`active_flag` 生成列 + `uk_product_active`）→ **捕 `1062` 即 `3004`，不先查后插**；
5. `UPDATE ct_product SET status=2 WHERE id=? AND status=0` → 影响 0 行则回滚 + `3004`；
6. 提交事务后调预支付；**失败不影响订单**，`payParams=null` + `payParamsError` 文案，前端可调 `POST /orders/{orderNo}/prepay` 重试。

为什么要第 4、5 两步都做：第 4 步的生成列唯一索引是**跨实例/并发下的最终防线**，第 5 步 CAS 保证商品不会停留在"在售但已有单"的中间态。

错误：`1007` `1008` `2001` `2002` `2003` `2004` `3004` `3005`

#### API-O03 发起 / 重新发起支付
`POST /orders/{orderNo}/prepay` · 需登录 · FR-403

无请求体。

```json
{ "payParams": { "timeStamp": "...", "nonceStr": "...", "package": "prepay_id=wx...", "signType": "RSA", "paySign": "..." },
  "payExpireInSec": 1790 }
```

- 仅 `trade_status=0` 且未过期；已过期返回 `3003`（前端提示回订单列表）。
- 同一订单重复调用：`prepay_id` 未过期则复用，过期则重新下单（微信侧允许）。
- **不新建 `ct_payment` 行**，一个订单一行，更新 `prepay_id`。

错误：`3001` `3002` `3003` `3101` `3104`

#### API-O04 支付结果查询（前端主动补偿）
`GET /orders/{orderNo}/pay-status` · 需登录 · FR-404

```json
{ "paid": true, "tradeStatus": "WAIT_DELIVER", "payTime": "2026-10-25 20:33:10" }
```

- `paid=false` 且已过期 → 服务端主动调微信查单一次（防回调丢失），查到已支付则补记流水并推进状态（**幂等**）。
- 前端策略：支付返回后立即查 1 次，2s 后查第 2 次，仍未支付则提示"支付结果确认中，可在订单列表查看"。

#### API-O05 我的订单列表
`GET /orders` · 需登录 · FR-415

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `role` | enum | 是 | `BUY`（我买到的）/ `SELL`（我卖出的） |
| `status` | enum | 否 | `WAIT_PAY`/`WAIT_DELIVER`/`WAIT_CONFIRM`/`FINISHED`/`REFUNDING`（退款含 REFUNDED） |
| `cursor` `limit` | — | 否 | 默认 10 条（PRD） |

```json
{ "list": [ { "orderNo": "CM20261025203155000007", "productId": "1024", "title": "...", "cover": "...",
    "totalAmount": "45.00", "tradeStatus": "WAIT_CONFIRM", "statusText": "待确认收货",
    "counterparty": { "nickname": "小鱼", "avatar": "..." },
    "createdAt": "2026-10-25 20:31:55",
    "countdown": { "field": "autoConfirm", "remainSec": 259180 },
    "primaryAction": { "action": "CONFIRM", "text": "确认收货" } } ],
  "nextCursor": null, "hasMore": false }
```

`primaryAction` 服务端算：`WAIT_PAY`→"去支付"；`WAIT_DELIVER`（买家）→"等待卖家发货"/（卖家）→"上传凭证"；`WAIT_CONFIRM`（买家）→"确认收货"；`FINISHED`→"再逛逛"（无动作）。**列表不返回 `platformFee`**（买家视角）。

#### API-O06 订单详情（双视角）
`GET /orders/{orderNo}` · 需登录（仅参与方） · FR-416/418

```json
{ "orderNo": "CM20261025203155000007", "role": "BUY", "tradeStatus": "WAIT_CONFIRM", "statusText": "待确认收货",
  "product": { "id": "1024", "title": "...", "cover": "...", "condLevel": "LIKE_NEW", "condText": "几乎全新" },
  "amounts": { "totalAmount": "45.00", "platformFee": null, "settleAmount": null, "feeVisible": false },
  "contact": { "name": "张三", "phone": "138****8000", "phoneTail": "8000" },
  "counterparty": { "id": "10023", "nickname": "小鱼", "avatar": "..." },
  "deliveryType": "MEET", "meetPlace": "紫金港校区图书馆西门", "remark": "",
  "proof": { "images": [ "/mk/upload/2026/10/25/p1.jpg" ], "deliverAt": "2026-10-25 21:10:00" },
  "timeline": [ { "status": "WAIT_PAY", "text": "提交订单", "time": "2026-10-25 20:31:55" },
                { "status": "WAIT_DELIVER", "text": "支付成功", "time": "2026-10-25 20:33:10" },
                { "status": "WAIT_CONFIRM", "text": "卖家已交付", "time": "2026-10-25 21:10:00" } ],
  "countdown": { "field": "autoConfirm", "remainSec": 259180, "deadline": "2026-10-28 21:10:00" },
  "actions": ["CONFIRM", "APPLY_REFUND"],
  "refund": null, "settlement": null,
  "createdAt": "2026-10-25 20:31:55" }
```

| 字段 | 买家 | 卖家 |
| --- | --- | --- |
| `amounts.platformFee` | 按 `mk.fee.buyer.visible`：`0`→`null`；`1`→实值 + `feeBearer=SELLER` | 实值（`feeVisible=true`） |
| `amounts.settleAmount` | **恒为 `null`**（卖家实收属他人财务信息，配不配都不给买家） | 实值 |
| `contact` | 对方（卖家）联系方式，支付后完整 | 买家联系方式，支付后完整 |
| `settlement` | 不返回（`null`） | 返回结算状态与到账时间 |
| `proof` | 卖家提交的凭证 | 同 |

- **`mk.fee.buyer.visible` 只管"看不看得见服务费"，不改任何金额**。买家实付恒等于标价（服务费向卖家收），所以开启展示时前端文案必须是「平台服务费 ¥0.90（由卖家承担）」，不能出现"另需支付"的表述——否则等于自己造了一次客诉。
- 开启展示时买家侧多返回 `feeBearer`（固定 `SELLER`），前端据此决定那一行的说明文案；不返回则前端整块隐藏，**不做"字段为空就显示 0"的兜底**。
- `contact.phone` 未支付时返回 `null` + `actions` 不含 `VIEW_CONTACT`（`3008` 的保护）。
- `timeline` 读 `ct_order_log`（FR-418），按 `id` 升序；文案由服务端映射。
- `actions` 是**唯一**的按钮来源，前端不自己判断（避免"卖家能看到确认收货按钮"这类越权 UI）。

错误：`3001` `3006`

#### API-O07 查看对方联系方式
`POST /orders/{orderNo}/view-contact` · 需登录（仅参与方） · FR-416

```json
{ "phone": "13800138000", "name": "小鱼" }
```

- 前置：`pay_status=1`，否则 `3008`。
- 服务端解密 `contact_phone_cipher`；**每次调用记日志**（谁看了谁的号码，争议时举证）。

#### API-O08 取消订单
`POST /orders/{orderNo}/cancel` · 需登录（仅买家） · FR-406

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `reason` | string | 否 | 枚举 `NOT_WANT`/`WRONG_INFO`/`OTHER` |

```json
{ "tradeStatus": "CANCELED", "productStatus": "ON_SALE" }
```

- 仅 `trade_status=0`；已支付拒绝（`3002`，引导走退款）。
- 事务：订单置 4 → 商品回 `ON_SALE`（`WHERE id=? AND status=2`）→ 关微信预支付单（失败仅告警）。
- 幂等：`trade_status` CAS，重复调用返回 `3002`。

#### API-O09 上传交付凭证
`POST /orders/{orderNo}/proof` · 需登录（仅卖家） · FR-407

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `images` | string[] | 是 | 1-3 个已上传 URL |
| `note` | string | 否 | ≤200 字，写 `ct_order_log.remark`（`ct_order_proof` 不存文案） |

```json
{ "tradeStatus": "WAIT_CONFIRM", "deliverAt": "2026-10-25 21:10:00",
  "autoConfirmAt": "2026-10-28 21:10:00", "autoConfirmInSec": 259200 }
```

- 仅 `trade_status=1`；成功置 2 + 写 `deliver_time` + `auto_confirm_time = now + 72h`。
- 幂等：同一订单重复提交返回首次结果（`ct_order_proof` 按 `(order_id,url)` 去重）；`trade_status` 已是 2 时直接返回当前状态（`code=0`），**不报错**（弱网重试友好）。

错误：`3001` `3002` `3006` `3007`

#### API-O10 确认收货
`POST /orders/{orderNo}/confirm` · 需登录（仅买家） · FR-408/409/410

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `confirmed` | bool | 是 | 前端二次弹窗勾选结果；`false` 直接返回 `1001`（防误触） |

```json
{ "tradeStatus": "FINISHED", "finishAt": "2026-10-25 21:20:00", "confirmType": "MANUAL",
  "settlement": { "status": "ARRIVED", "amount": "44.10", "arriveAt": "2026-10-25 21:20:04" } }
```

- **这是 MARKET 唯一的完成入口**（卖家 `confirm` 一律 `1003`）。
- 同步链路：CAS 订单 2→3 → 商品置 `SOLD` + `sold_time` → `SettlementFacade.createOnFinish()` 建结算单（`uk_order` 唯一）→ 审核 → 调商家转账 → 回填结算状态。
- 转账失败**不回滚完成状态**（订单已完成是事实），返回 `settlement.status=RETRYING|MANUAL`，前端文案"结算处理中"。
- 超时自动确认（`confirm_type=2`）走同一 Service 方法，仅入口不同。

错误：`3001` `3002` `3006` `3301`

#### API-O11 订单状态日志
`GET /orders/{orderNo}/logs` · 需登录（仅参与方） · FR-418

```json
{ "list": [ { "fromStatus": "WAIT_PAY", "toStatus": "WAIT_DELIVER", "operatorType": "BUYER",
    "remark": "支付成功", "time": "2026-10-25 20:33:10" } ] }
```

详情页已内联 `timeline`，此接口供"查看完整记录"与客服排查（管理端复用）。

### 4.6 支付

#### API-PY01 支付回调
`POST /payment/notify` · 免鉴权（微信平台公钥验签） · FR-404

请求体为微信 V3 加密报文（`resource.ciphertext`）。处理：
1. 验签（`Wechatpay-Signature` + 平台证书/公钥）；
2. AES-256-GCM 解密 `resource`；
3. 校验 `out_trade_no` 存在、`amount.total` = 订单 `total_amount`（分）；
4. `UPDATE ct_payment SET status=1 WHERE out_trade_no=? AND status=0` → 影响 0 行说明已处理，直接返回 200；
5. `UPDATE ct_order SET trade_status=1, pay_status=1, pay_time=now WHERE order_no=? AND trade_status=0`；
6. 写消息（卖家"有新订单"、买家"支付成功"）+ 请求订阅消息授权额度消耗。

响应：成功 `{"code":"SUCCESS","message":"成功"}`（微信要求的格式，**不是**本项目统一响应体）；失败 HTTP 500 + `{"code":"FAIL","message":"..."}` 触发重推。

要点：**回调必须先落 `raw_notify` 再执行业务**，解密后原文入库，避免"业务失败但报文丢失"无法复盘。

#### API-PY02 退款回调
`POST /payment/refund/notify` · 免鉴权 · FR-413

处理同 PY01：验签 → 解密 → `ct_refund.status` CAS → 订单置 `REFUNDED`（`pay_status=2`）→ 商品回 `ON_SALE`（若期间无新订单）→ 通知双方。

#### API-PY03 微信支付配置查询（内部）
`GET /payment/config` · 仅管理端

```json
{ "mchId": "1707684859", "appId": "wx58e0b2c3308470af", "notifyUrl": "https://hyfastservice.com/mk/api/payment/notify",
  "certExpireAt": "2027-01-23", "sandbox": false }
```

用于后台"支付配置"自检页：证书到期前 30 天告警。

### 4.7 退款

#### API-R01 申请退款
`POST /orders/{orderNo}/refunds` · 需登录（仅买家） · FR-412

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `reasonType` | enum | 是 | `NOT_DELIVERED`/`MISMATCH`/`DAMAGED`/`OTHER` |
| `reason` | string | 是 | ≥5 字，≤300 |
| `evidence` | string[] | 否 | 0-3 张 URL |

```json
{ "refundNo": "RF20261025213000001", "status": "WAIT_SELLER", "statusText": "待卖家处理",
  "amount": "45.00", "expireAt": "2026-10-27 21:30:00", "expireInSec": 172800 }
```

- 可退状态：`trade_status in (1,2)`，否则 `3203`。
- 同一订单同时只能有 1 笔处理中退款（`uk_order_active` → `3201`）。
- 提交后订单置 `REFUNDING`，通知卖家。
- **全额退款**（PRD 明确），不支持部分退款。

#### API-R02 退款详情
`GET /orders/{orderNo}/refunds/latest` · 需登录（参与方）

返回最近一笔退款单（含双方陈述、凭证、仲裁结果）。无退款返回 `data=null`。

#### API-R03 卖家同意退款
`POST /refunds/{refundNo}/agree` · 需登录（仅卖家） · FR-413

```json
{ "status": "REFUNDING", "statusText": "退款中" }
```

同意后立即调微信退款（`out_refund_no=refund_no`），同步返回"退款中"；到账以回调为准。

#### API-R04 卖家拒绝退款
`POST /refunds/{refundNo}/reject` · 需登录（仅卖家） · FR-413

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `rejectReason` | string | 是 | ≥5 字，≤300 |

拒绝后 `status=WAIT_ARBITRATE`（订单保持 `REFUNDING`），通知买家"已转客服仲裁"，客服可见。

#### API-R05 买家撤回退款
`POST /refunds/{refundNo}/withdraw` · 需登录（仅买家） · FR-412

仅 `WAIT_SELLER`/`WAIT_ARBITRATE` 可撤回；撤回后订单回到退款前状态（待交付/待确认，按 `deliver_time` 判断）。

错误：`3202` `3203` `3205`

### 4.8 结算（我的收入）

#### API-ST01 结算单列表
`GET /settlements` · 需登录（卖家） · FR-417

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `status` | enum | 否 | 空=全部 |
| `cursor` `limit` | — | 否 | — |

```json
{ "list": [ { "billNo": "SB20261025212000001", "orderNo": "CM...", "productTitle": "...",
    "totalAmount": "45.00", "platformFee": "0.90", "amount": "44.10",
    "status": "WAIT_CONFIRM", "statusText": "待确认收款", "packageInfo": "wx...",
    "expireAt": "2026-10-26 21:20:00", "createdAt": "2026-10-25 21:20:00" } ],
  "nextCursor": null, "hasMore": false }
```

`WAIT_CONFIRM` 置顶（PRD"高亮"），排序：`status=2 优先` → `create_time DESC`（走 `(seller_id,status,create_time)` 索引，两段查询 UNION 或 `ORDER BY FIELD()`；见 §6.1 偏差 5）。

#### API-ST02 收入汇总
`GET /settlements/summary` · 需登录 · FR-417

```json
{ "totalArrived": "1024.30", "pendingAmount": "88.60", "waitConfirmCount": 1,
  "needSetupReceive": false }
```

`needSetupReceive=true` → 卖家未开通收款能力，展示引导（FR-107）。

#### API-ST03 确认收款后同步
`POST /settlements/{billNo}/sync` · 需登录（卖家） · FR-411

```json
{ "status": "ARRIVED", "arriveAt": "2026-10-25 21:25:00", "retryCount": 0 }
```

用户从微信确认页返回后调用：服务端主动查转账单状态并回写。未到账返回 `3302`（前端保持"处理中"，不报错弹窗）。

#### API-ST04 转账回调
`POST /settlement/notify` · 免鉴权 · FR-410

微信商家转账回调：验签 → 更新 `ct_settlement.status=3` + `arrive_time` → 通知卖家"收入到账"。

#### 4.8.1 收款授权（免确认收款，TA01~TA04）

> 迁移自 MagicSenior 的「用户确认授权」模式（`/v3/fund-app/mch-transfer/user-confirm-authorization`）。
> 卖家授权后，结算走**免确认转账**；未授权回落「需收款人确认」模式（每笔手动确认，24h 未确认微信关单退款）。
> 本地 `cm.pay.enabled=false` 时 `enabled=false`，前端跳过强门槛。

#### API-TA01 查询授权状态
`GET /transfer-auth/status` · 需登录

```json
{ "status": 2, "authorized": true, "enabled": true, "authorizationId": "AUTH20261027..." }
```

`status`：0 未授权 / 1 授权中 / 2 已授权；`enabled`：商家转账是否已开通配置。卡在 1 时服务端会主动向微信刷新一次。

#### API-TA02 发起授权
`POST /transfer-auth/init` · 需登录

```json
{ "outAuthorizationNo": "AUTH20261027153000ABCD1234", "packageInfo": "wx...", "status": 1 }
```

前端拿 `packageInfo` 调 `wx.requestMerchantTransfer({ mchId, appId, package })` 拉起原生授权页；已授权时直接返回 `status=2`、`packageInfo=null`。失败返回 `3401`。

#### API-TA03 重置授权中
`POST /transfer-auth/reset` · 需登录

```json
{ "status": 0 }
```

用户杀掉微信授权页后本地会卡在 1，重新发起前先重置。已授权（2）不允许重置。

#### API-TA04 授权结果回调
`POST /payment/transfer-auth/notify` · 免鉴权

微信回调授权结果：验签 → 解密 → 按 `out_authorization_no` 更新 `ct_user_wallet.transfer_auth_status`。
`TAKING_EFFECT` 置 2 并落 `authorization_id`；`CANCELLED` / `FAIL` 回到 0。响应体为微信规定的裸 `{"code":"SUCCESS","message":"成功"}`；本地找不到授权记录返回 500 让微信重推。

#### 发布强门槛（API-P09 变更）
`POST /products` 在原有校验后增加 `transferAuthService.requireAuthorized(sellerId)`，未授权返回 `3402`（`cm.pay.enabled=false` 时自动放行）。编辑商品（`PUT /products/{id}`）不受此门槛影响。

### 4.9 求购

#### API-W01 求购广场
`GET /wanted` · 免鉴权 · FR-802

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `categoryId` | int | 否 | — |
| `cursor` `limit` | — | 否 | — |
| `guestSchoolId` | int | 否 | **v1.2 游客参数**：仅无 token 时生效；带 token 时忽略 |

```json
{ "list": [ { "id": "501", "title": "求一本《数据结构》严蔚敏版", "budgetMin": "20.00", "budgetMax": "40.00",
    "categoryName": "教材书籍", "condText": "不限", "publishAt": "2026-10-24 10:00:00",
    "remainDays": 14, "isMine": false } ],
  "nextCursor": "...", "hasMore": true }
```

只返回本校 `status=0` 且 `expire_time > now()`；`remainDays` 服务端算（前端不猜）。

#### API-W02 求购详情
`GET /wanted/{id}` · 免鉴权 · FR-803

```json
{ "id": "501", "title": "...", "description": "...", "budgetMin": "20.00", "budgetMax": "40.00",
  "categoryId": 1, "categoryName": "教材书籍", "condLevel": null, "condText": "不限",
  "deliveryType": "MEET", "status": "ACTIVE", "statusText": "有效",
  "expireAt": "2026-11-08 10:00:00", "remainDays": 14,
  "viewCount": 32, "contactCount": 5, "isMine": false,
  "publisher": { "id": "10023", "nickname": "小鱼", "avatar": "..." },
  "canContact": true, "contactTip": null }
```

- **不含联系方式**（要单独调 W04，做频控与计数）。
- `canContact=false` + `contactTip`（"今日查看次数已用完"）时前端按钮置灰。

#### API-W03 发布求购
`POST /wanted` · 需登录 · FR-801/806

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `title` | string | 是 | 2-40 字 |
| `categoryId` | int | 是 | — |
| `budgetMin` | string | 否 | ≥0.10 |
| `budgetMax` | string | 是 | ≥0.10 且 ≥ `budgetMin` |
| `condLevel` | enum | 否 | 空=不限 |
| `deliveryType` | enum | 是 | 默认 `MEET` |
| `description` | string | 否 | ≤200 字 |
| `contact` | object | 是 | 至少 1 项 |

```json
{ "id": "502", "expireAt": "2026-11-09 20:40:00", "status": "ACTIVE" }
```

机审同商品（`1009`）；`schoolId` 取 token；有效期 15 天。

#### API-W04 查看求购人联系方式
`POST /wanted/{id}/contact` · 需登录 · FR-803

```json
{ "phone": "13800138000", "wechat": "fish_2026", "qq": "", "remainTodayCount": 9 }
```

频控：单用户 10 次/日（`4003`）；每次成功调用 `contact_count+1`（计入撮合统计）。不返回给自己（`4004`）。

#### API-W05 标记已解决
`POST /wanted/{id}/resolve` · 需登录（仅发布人） · FR-803

`{ "status": "RESOLVED", "resolveAt": "..." }`；标记后广场不再展示。

#### API-W06 关闭求购
`POST /wanted/{id}/close` · 需登录（仅发布人） · FR-804

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `reason` | string | 否 | ≤100 字，写 `close_reason` |

#### API-W07 重新发布
`POST /wanted/{id}/republish` · 需登录（仅发布人） · FR-804

复制原内容生成**新**求购（新 id、新 15 天有效期），原单保持"已过期"。返回新 id。

#### API-W08 我的求购
`GET /wanted/mine` · 需登录 · FR-601

同上列表结构，含全部状态（有效/已解决/已过期/已关闭），`actions` 服务端算（`resolve`/`close`/`republish`）。

#### API-W09 求购角标
`GET /wanted/new-count` · 免鉴权 · FR-301

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `guestSchoolId` | int | 否 | **v1.2 游客参数**：仅无 token 时生效；带 token 时忽略 |

本校近 7 天新增有效求购数；游客无 token 时按 `guestSchoolId` 参数统计，两皆无返回 0。

```json
{ "weekNewCount": 12 }
```

本校近 7 天新增有效求购数；缓存 5 分钟（键含 `schoolId`）。

### 4.10 消息、订阅与提醒

#### API-M01 消息列表
`GET /messages` · 需登录 · FR-501/502

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `type` | enum | 否 | `TRADE`/`SYSTEM`/`ALERT`；空=全部 |
| `cursor` `limit` | — | 否 | 默认 20 |

```json
{ "list": [ { "id": "9001", "type": "TRADE", "title": "你的订单已支付", "content": "买家已付款，请尽快交付",
    "bizType": "ORDER", "bizId": "1099", "targetPath": "/pages/p10-order-detail-seller?orderNo=CM...",
    "isRead": false, "createdAt": "2026-10-25 20:33:10" } ],
  "nextCursor": null, "hasMore": false }
```

`targetPath` 由服务端拼（`bizType`+`bizId` 映射），**失效目标返回 `null`**，前端只展示文案不跳转（FR-907）。

#### API-M02 未读数
`GET /messages/unread-count` · 需登录 · FR-503

```json
{ "total": 5, "byType": { "TRADE": 3, "SYSTEM": 1, "ALERT": 1 } }
```

`total>99` 由前端显示"99+"。

#### API-M03 单条已读
`POST /messages/{id}/read` · 需登录 · FR-501

返回 `{ "unreadTotal": 4 }`（省一次请求）。

#### API-M04 全部已读
`POST /messages/read-all` · 需登录 · FR-501

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `type` | enum | 否 | 空=全部类型 |

#### API-M05 订阅列表
`GET /subscriptions` · 需登录 · FR-901

```json
{ "settings": { "enabled": true, "wxEnabled": { "PRICE_DROP": true, "WANTED_HIT": false } },
  "keywords": [ { "id": "11", "keyword": "考研数学", "schoolId": 3 } ],
  "categories": [ { "id": "12", "targetId": 1, "name": "教材书籍" } ],
  "limits": { "keywordMax": 10, "categoryMax": 10 } }
```

#### API-M06 新增订阅
`POST /subscriptions` · 需登录 · FR-901/902

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `type` | enum | 是 | `KEYWORD` / `CATEGORY` |
| `keyword` | string | 条件 | `type=KEYWORD` 必填，2-20 字 |
| `targetId` | int | 条件 | `type=CATEGORY` 必填，分类 ID |

```json
{ "id": "13", "type": "KEYWORD", "keyword": "机械键盘" }
```

上限各 10（`5002`）；重复订阅返回既有行（`code=0`，不报 5003）。

#### API-M07 删除订阅
`DELETE /subscriptions/{id}` · 需登录

**收藏降价订阅不在此列表**（它由收藏行为隐式创建/删除，见 P06）。

#### API-M08 提醒设置（读 / 写）
`GET /subscriptions/settings` · `PUT /subscriptions/settings` · 需登录 · FR-901/904

`PUT` 请求体：

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `enabled` | bool | 是 | 关闭后所有**订阅类**提醒停发（订单类系统消息不受影响） |

`GET` 响应（免打扰时段与日上限由服务端下发，小程序不硬编码）：

```json
{ "enabled": true, "quietStart": "22:00", "quietEnd": "08:00", "dailyLimit": 3 }
```

- 写库：`UPDATE ct_user SET alert_enabled=? WHERE id=?`（v1.1 决策 D16）。
- **为什么落库不落 Redis**：Redis 清库或换实例会让"用户关掉的提醒自己又开了"，这是用户当场能感知的体验事故，而成本只是一列。
- 推送前必须查 `ct_user.alert_enabled`，**且只对订阅类模板生效**（`NEW_PRODUCT`/`PRICE_DROP`/`WANTED_HIT`）；`PAY_SUCCESS`/`TO_CONFIRM`/`REFUND_RESULT`/`SETTLE_ARRIVE` 属交易通知，总开关关掉也必须发——否则买家收不到"该确认收货了"，会变成资金纠纷。
- 原设计的 `wxEnabled`（按模板粒度开关）**已删除**：P23 只有一个总开关，没有模板级 UI，留着就是永远为空的死字段。真要做细粒度，届时扩 `ct_subscription`，别给 `ct_user` 堆 JSON。

#### API-M09 订阅额度上报
`POST /subscriptions/wx-quota` · 需登录 · FR-505

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `templateKey` | enum | 是 | `PAY_SUCCESS`/`TO_CONFIRM`/`REFUND_RESULT`/`SETTLE_ARRIVE`/`NEW_PRODUCT`/`PRICE_DROP`/`WANTED_HIT` |

`ct_wx_quota.remain_cnt + 1`（`uk_user_template` 冲突则 `UPDATE ... remain_cnt=remain_cnt+1`）。

```json
{ "templateKey": "PRICE_DROP", "remainCount": 2 }
```

**为什么必须由前端报**：一次性订阅的"用户点了允许"只有客户端知道，服务端只能收到微信的发送结果，无法反推额度。

### 4.11 AI 发布助手

#### API-AI01 图生文建议
`POST /ai/publish-suggest` · 需登录 · FR-1001/1003/1005

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `imageUrl` | string | 是 | 必须先上传（≤500KB 压缩图，见 FR-1004） |
| `categoryId` | int | 否 | 已知分类则提升准确率 |
| `titleDraft` | string | 否 | 用户已输入的标题 |

```json
{ "title": "九成新《高等数学》同济第七版 上册", "description": "自用一学期，...",
  "categoryId": 1, "categoryName": "教材书籍",
  "source": "AI", "fallbackReason": null, "disclaimer": "AI 生成，请核对后发布" }
```

- 超时 8s（内部 AI 调用 6.5s + 余量）；失败/超时/未配 key → `source=RULE` + `fallbackReason`，**仍返回 200 + 模板文案**（FR-1003：任何情况不阻断发布）。
- 输出做违禁词与型号正则校验（FR-1005），命中则降级为模板。
- 每日 20 次（`6002`）；写 `ct_ai_log`（耗时为 0 的降级也记，`fallback=1`）。

错误：`6001` `6002` `6003`

#### API-AI02 价格参考
`GET /ai/price-reference` · 需登录 · FR-1002

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `categoryId` | int | 是 | — |
| `kw` | string | 否 | 标题关键词，用于相似匹配 |

```json
{ "available": true, "median": "42.00", "min": "30.00", "max": "68.00", "sampleCount": 12, "windowDays": 90 }
```

- 数据源：本校同分类 + 标题相似（`LIKE`）的近 90 天 `status=3`（已售出）订单。
- `sampleCount < 5` → `available=false` + 文案（**不得编造**，FR-1002 硬要求）。
- 统计口径每 6 小时批量算一次，写 Redis（`mk:price:{schoolId}:{catId}`），不实时扫订单表。

#### API-AI03 AI 额度
`GET /ai/quota` · 需登录 · FR-1004/1006

```json
{ "enabled": true, "remainToday": 17, "dailyLimit": 20 }
```

`enabled=false` → 前端隐藏入口（P13 不显示"AI 帮我写"）。

### 4.12 管理后台

统一前缀 `/admin`，除 `POST /admin/login` 外均需 `scope=admin`。所有写操作**必须**写 `ct_admin_log`（操作前后的 JSON 快照 + IP + UA，FR-710）。

| 编号 | 方法与路径 | 说明 | FR |
| --- | --- | --- | --- |
| API-AD01 | `POST /admin/login` | 账号密码登录 → `{token, admin, menus, perms}`；连错 5 次锁 15 分钟（Redis） | 701 |
| API-AD02 | `POST /admin/logout` | 退出，token 入黑名单 | 701 |
| API-AD03 | `GET /admin/me` | 当前管理员 + 菜单 + 按钮权限码 | 701 |
| API-AD04 | `GET /admin/schools` | 列表（含关联用户/商品数）；`page/pageSize` | 702 |
| API-AD05 | `POST /admin/schools` | 新增 | 702 |
| API-AD06 | `PUT /admin/schools/{id}` | 修改 | 702 |
| API-AD07 | `DELETE /admin/schools/{id}` | 删除；有关联数据则 `1003`（只能停用） | 702 |
| API-AD08 | `GET /admin/categories` | 列表（含在售数） | 703 |
| API-AD09 | `POST /admin/categories` | 新增 | 703 |
| API-AD10 | `PUT /admin/categories/{id}` | 修改 | 703 |
| API-AD11 | `DELETE /admin/categories/{id}` | 有在售商品则 `1003`（只能停用） | 703 |
| API-AD12 | `GET /admin/products` | 筛选：`schoolId/categoryId/status/kw/sellerId/dateRange` | 704 |
| API-AD13 | `GET /admin/products/{id}` | 详情（含图片、卖家、订单简况） | 704 |
| API-AD14 | `POST /admin/products/{id}/approve` | 审核通过（抽检场景，从不需审 → 在售） | 704 |
| API-AD15 | `POST /admin/products/{id}/reject` | 驳回，`reason` 必填 | 704 |
| API-AD16 | `POST /admin/products/{id}/off-shelf` | 强制下架，`reason` 必填 | 704 |
| API-AD17 | `POST /admin/products/{id}/restore` | 恢复上架 | 704 |
| API-AD18 | `GET /admin/orders` | 全量筛选：`orderNo/schoolId/status/buyerId/sellerId/dateRange` | 705 |
| API-AD19 | `GET /admin/orders/{orderNo}` | 详情：状态日志、凭证、金额、结算、退款 | 705 |
| API-AD20 | `POST /admin/orders/{orderNo}/remark` | 标记异常单（内部备注，不影响状态） | 705 |
| API-AD21 | `GET /admin/orders/export` | 导出 CSV（异步生成，返回下载 URL） | 705 |
| API-AD22 | `GET /admin/refunds` | 退款单列表（按状态分组） | 706 |
| API-AD23 | `GET /admin/refunds/{refundNo}` | 详情（双方陈述、凭证、时间线） | 706 |
| API-AD24 | `POST /admin/refunds/{refundNo}/arbitrate` | 仲裁：`{result: BUYER 或 SELLER, remark 必填}` | 706 |
| API-AD25 | `POST /admin/refunds/{refundNo}/retry` | 退款失败重试 | 706 |
| API-AD26 | `GET /admin/settlements` | 结算单列表（失败/人工单优先） | 707 |
| API-AD27 | `POST /admin/settlements/{billNo}/retry` | 手动重试转账 | 707 |
| API-AD28 | `GET /admin/finance/daily` | 对账视图：`date` → GMV/服务费/退款/已出账/差异 | 707 |
| API-AD29 | `GET /admin/wanted` | 求购列表筛选 | 807 |
| API-AD30 | `GET /admin/wanted/{id}` | 求购详情 + 撮合统计 | 807 |
| API-AD31 | `POST /admin/wanted/{id}/off-shelf` | 强制下架，`reason` 必填 | 807 |
| API-AD32 | `GET /admin/configs` | 参数列表（分页 + 键搜索） | 708 |
| API-AD33 | `PUT /admin/configs/{key}` | 修改值；**不允许新增键**（键不存在 → `9004`） | 708 |
| API-AD34 | `GET /admin/dashboard/overview` | 今日/7 日/30 日核心指标 + 待办卡 | 709 |
| API-AD35 | `GET /admin/dashboard/trend` | 折线数据（`metric` + `range` + `schoolId`） | 709 |
| API-AD36 | `GET /admin/logs` | 操作日志检索（`adminId/action/targetType/dateRange`） | 710 |
| API-AD37 | `GET /admin/admins` | 管理员列表 | 701 |
| API-AD38 | `POST /admin/admins` | 新增管理员（指定角色与数据范围） | 701 |
| API-AD39 | `PUT /admin/admins/{id}` | 修改（含启停） | 701 |
| API-AD40 | `GET /admin/roles` | 角色与权限码 | 701 |
| API-AD41 | `PUT /admin/roles/{id}` | 修改角色权限（`perm_json`） | 701 |

**数据范围强制**：`dataScope=SCHOOL` 的管理员，所有列表查询自动追加 `school_id = admin.schoolId`，**在 Mapper 层统一拼接**（`@DataScope` 注解 + 拦截器），不允许各 Service 自己判断——这是最容易出越权的地方。

`PUT /admin/configs/{key}` 的键白名单来自 `sql/data.sql` 的 42 条初始参数，改值前校验 `value_type` 与范围（如费率 ∈ [0,1]），并**禁用新增**（键表见 §6.2）。改 `mk.site.agreement.version` 需二次确认弹窗（等于全量用户重认协议）。

---

## 5. 关键链路时序

### 5.1 登录与选校（首次进入）

```mermaid
sequenceDiagram
    autonumber
    participant MP as 小程序
    participant BE as mk-backend
    participant WX as 微信 openapi
    participant DB as MySQL
    MP->>BE: POST /auth/login {code, agreementAccepted:true}
    BE->>WX: GET /sns/jscode2session?js_code=code
    WX-->>BE: openid, session_key
    BE->>DB: SELECT * FROM ct_user WHERE openid=?
    alt 不存在
        BE->>DB: INSERT ct_user(openid, status=0, school_id=NULL)
    end
    BE->>DB: UPDATE last_login_time
    BE-->>MP: JWT(uid, schoolId=null, exp=7d) + needSchool=true
    MP->>BE: GET /schools
    BE-->>MP: 分组学校 + 热门
    MP->>BE: PUT /user/school {schoolId:3}
    BE->>DB: UPDATE ct_user SET school_id=3
    BE->>BE: 失效 mk:feed:3:* 缓存
    BE-->>MP: 新 JWT(schoolId=3) + school
    MP->>MP: 覆盖本地 token，进首页
```

**要点**：`schoolId` 进 token，所以**选校必须返回新 token**；否则后续接口仍报 `1007`。这是最容易漏的一步。

### 5.2 下单 → 支付

```mermaid
sequenceDiagram
    autonumber
    participant MP as 小程序
    participant BE as mk-backend
    participant DB as MySQL
    participant WX as 微信支付 V3
    MP->>BE: GET /orders/confirm-info?productId=1024
    BE-->>MP: 商品快照 + 默认联系人 + 实付金额
    MP->>BE: POST /orders {productId, phone, meetPlace, expectedPrice}
    BE->>DB: SELECT price,status,seller_id,school_id FROM ct_product WHERE id=?
    BE->>BE: 校验(在售/非本人/同校/价格未变/应结≥0.10)
    BE->>BE: platformFee=calc(price), settle=price-fee
    BE->>DB: INSERT ct_order(...)  ← uk_product_active 捕 1062
    BE->>DB: UPDATE ct_product SET status=2 WHERE id=? AND status=0
    BE->>DB: COMMIT
    BE->>WX: POST /v3/pay/transactions/jsapi (out_trade_no=order_no, amount=price*100)
    WX-->>BE: prepay_id
    BE->>DB: INSERT ct_payment(prepay_id, status=0)
    BE-->>MP: orderNo + payParams(已签名)
    Note over BE,MP: 预支付失败不影响下单 → payParams=null
    MP->>WX: wx.requestPayment(payParams)
    WX-->>MP: 支付成功/取消/失败
    MP->>BE: GET /orders/{orderNo}/pay-status
    BE-->>MP: paid=true, tradeStatus=WAIT_DELIVER
```

### 5.3 支付回调（双通道幂等）

```mermaid
sequenceDiagram
    autonumber
    participant WX as 微信支付
    participant BE as mk-backend
    participant DB as MySQL
    participant MQ as 消息/订阅
    WX->>BE: POST /payment/notify (加密报文)
    BE->>BE: 验签(平台公钥) + AES-GCM 解密
    BE->>DB: UPDATE ct_payment SET raw_notify=?, notify_time=now
    BE->>DB: SELECT amount FROM ct_order WHERE order_no=?  ← 金额核对
    alt 金额不符
        BE->>BE: 告警日志 + 返回 FAIL
    end
    BE->>DB: UPDATE ct_payment SET status=1 WHERE out_trade_no=? AND status=0
    alt 影响行数=0（已处理）
        BE-->>WX: 200 SUCCESS（幂等返回）
    end
    BE->>DB: UPDATE ct_order SET trade_status=1,pay_status=1,pay_time=now WHERE order_no=? AND trade_status=0
    BE->>DB: INSERT ct_order_log(0→1, operator=SYSTEM)
    BE->>MQ: 卖家"新订单待交付" / 买家"支付成功"
    BE-->>WX: 200 {"code":"SUCCESS"}
```

**双通道**：即使回调全丢，用户回到小程序调 `/orders/{orderNo}/pay-status`，服务端主动查单可补回；两条路径都靠 `trade_status=0` 的 CAS 保证只推进一次。

### 5.4 确认收货 → 结算转账

```mermaid
sequenceDiagram
    autonumber
    participant MP as 小程序(买家)
    participant BE as mk-backend
    participant DB as MySQL
    participant WX as 微信商家转账
    MP->>BE: POST /orders/{orderNo}/confirm {confirmed:true}
    BE->>DB: UPDATE ct_order SET trade_status=3,finish_time=now WHERE order_no=? AND trade_status=2
    alt 影响行数=0
        BE-->>MP: 3002 状态已变化
    end
    BE->>DB: UPDATE ct_product SET status=3,sold_time=now WHERE id=? AND status=2
    BE->>DB: INSERT ct_order_log(2→3, operator=BUYER)
    BE->>DB: INSERT ct_settlement(order_id UNIQUE, amount=settle, out_bill_no)
    BE->>WX: POST /v3/fund-app/mch-transfer/transfer-bills
    alt 受理成功
        WX-->>BE: transfer_bill_no, package_info
        BE->>DB: status=2 待卖家确认 + package_info
    else 明确失败
        BE->>DB: retry_count+1, next_retry_time=now+10min, status=4
    end
    BE-->>MP: FINISHED + settlement{status, amount}
    Note over BE,WX: 卖家在微信确认收款 → 回调 /settlement/notify → status=3 到账
```

**关键**：订单完成与转账解耦。转账失败**不回滚**完成状态（买家已收货是事实），结算单独立重试 3 次（10min/1h/6h）后转人工。

### 5.5 退款与仲裁

```mermaid
sequenceDiagram
    autonumber
    participant B as 买家
    participant BE as mk-backend
    participant S as 卖家
    participant AD as 客服
    participant WX as 微信退款
    B->>BE: POST /orders/{orderNo}/refunds {reasonType, reason, evidence[]}
    BE->>BE: 校验 trade_status in (1,2)
    BE->>BE: 服务费怎么退？见下方说明
    BE->>BE: INSERT ct_refund(status=0) ← uk_order_active 捕 1062 → 3201
    BE->>BE: 订单置 REFUNDING，通知卖家
    alt 卖家 48h 内同意 / 超时自动同意
        S->>BE: POST /refunds/{refundNo}/agree
        BE->>WX: POST /v3/refund/domestic/refunds (out_refund_no, 全额)
        WX-->>BE: 受理
        BE->>BE: status=2 退款中
        WX->>BE: POST /payment/refund/notify
        BE->>BE: status=3 → 订单 REFUNDED → 商品回 ON_SALE
    else 卖家拒绝
        S->>BE: POST /refunds/{refundNo}/reject {rejectReason}
        BE->>BE: status=1 待仲裁，通知买家与客服
        AD->>BE: POST /admin/refunds/{refundNo}/arbitrate {result, remark}
        alt 支持买家
            BE->>WX: 执行退款（可重试）
        else 支持卖家
            BE->>BE: status=4 驳回 → 订单回到待确认
        end
    end
```

**退款的钱从哪来**：全额退款时平台把 `total_amount` 原路退回买家，`platform_fee` 一并退回（即平台不收服务费）。若此时结算**已完成到账**，需先从卖家追回或由平台承担——⚠️ 这是资金规则缺口，见 §7 待确认 2。

### 5.6 AI 发布助手（失败不阻断）

```mermaid
sequenceDiagram
    autonumber
    participant MP as 小程序
    participant BE as mk-backend
    participant AI as 大模型(OpenAI 兼容)
    MP->>BE: POST /upload/image (压缩图 ≤500KB)
    BE-->>MP: url
    MP->>BE: POST /ai/publish-suggest {imageUrl}
    BE->>BE: 校验开关/日限额(Redis)
    alt 已关闭
        BE-->>MP: 6001（前端隐藏入口，一般到不了）
    end
    BE->>AI: chat/completions (超时 6.5s, thinking disabled)
    alt 成功
        AI-->>BE: JSON {title, description, categoryId}
        BE->>BE: 违禁词 + 型号正则校验
        BE->>BE: INSERT ct_ai_log(success=1, fallback=0)
        BE-->>MP: source=AI + disclaimer
    else 超时 / 报错 / 类型异常
        BE->>BE: 规则模板（按分类）
        BE->>BE: INSERT ct_ai_log(success=0, fallback=1)
        BE-->>MP: 200 + source=RULE + fallbackReason
    end
    MP->>MP: 填充表单（可编辑），用户改完再发布
```

**教训直接搬过来**（原项目踩过）：模型可能把金额返成数字、字段返 `null`，**必须在入口做类型归一化**，否则整条响应被校验打回 → 被 `except` 吞掉 → 用户看到"没反应"。降级路径必须与 AI 路径**一起测**。

---

## 6. 与上游文档的偏差与取舍

设计过程中发现 9 处需要显式说明的地方。**偏差不是错误，但必须留痕**，否则阶段 6、7 会反复。

### 6.1 偏差清单

| # | 偏差 | 原因 | 处理 |
| --- | --- | --- | --- |
| 1 | 买家视角 `platformFee` 默认不返回、`settleAmount` 永不返回 | 决策 D15：是否展示服务费改为**后台可配**（`mk.fee.buyer.visible`，当前 `0`=隐藏） | 服务端按「配置 + 角色」双重裁剪；开启后多返回 `feeBearer=SELLER` |
| 2 | 下单响应内联 `payParams`，同时保留独立 `POST /orders/{orderNo}/prepay` | PRD FR-402 要求"返回 orderNo + 支付参数"，但预支付失败不能导致下单失败 | 内联为"尽力而为"，失败时 `payParams=null`；独立接口用于重试 |
| 3 | 新增商品联系方式接口 `GET /products/{id}/contact` | PRD 只规定求购 10 次/日，商品详情页 UI 里"联系卖家"必须有出处 | 已确认 **20 次/日**，并配置化为 `mk.product.contact.daily.limit`（与求购侧同一套机制，不再有代码常量） |
| 4 | 价格排序（`PRICE_ASC/DESC`）会产生 filesort | 现有索引 `(school_id,status,rank_time)` 不含 `price`；加 `(school_id,status,price)` 需评估写入成本 | v1 接受（单校在售千级，filesort 万行内 <5ms）；单校 >5000 件时再加索引 |
| 5 | 结算列表"待确认置顶"用两段查询 UNION | `ORDER BY FIELD(status,...)` 无法走 `(seller_id,status,create_time)` 索引 | 两段各取 20 条后归并；代码里封成一个 Mapper 方法 |
| 6 | 提醒总开关、协议同意状态**落库 `ct_user`** | 决策 D16：Redis 是缓存，清库/淘汰即丢；协议同意属合规留痕，必须可举证 | 新增 `alert_enabled` / `agreement_version` / `agreement_time` 三列（`sql/migrate/20261025_v1.1_*.sql`，幂等） |
| 7 | 管理端 CSV 导出改为异步任务 | 全量订单同步导出会打满 2 vCPU / 512MB 堆 | 同步生成小文件（<5 万行），超出返回 `1005` 提示缩小范围 |
| 8 | openapi.yaml 的 `servers.url` 含 `/mk/api` | 网关前缀在 nginx 层 | 代码生成时 `--base-path` 置空，避免路径双写 |
| 9 | 删除 `PUT /subscriptions/settings` 的 `wxEnabled` | P23 只有一个总开关，模板级开关既无 UI 也无数据来源 | 请求体只留 `enabled`；未来要做细粒度就扩 `ct_subscription`，不给 `ct_user` 堆 JSON |

### 6.4 阶段 6 实现期的偏差（2026-10-25 落地时新增）

| # | 偏差 | 原因 | 处理 |
| --- | --- | --- | --- |
| 10 | 学校列表 / 分类列表**未做 Redis 缓存**（原定 `mk:schools:list` 10 分钟、分类 5 分钟） | 学校 22 行、分类个位数，走覆盖索引实测 <1ms；加缓存要额外处理"后台改数据 → 删键 → 多实例失效"，此时收益为负 | `SchoolService` / `CategoryService` 内部不加缓存，接口不变；等单校量级上千或 QPS 成为瓶颈时在 Service 内换实现 |
| 11 | `GET /schools/nearby`（API-S02）**本期未实现** | 匹配策略依赖"逆地理编码得到城市"，涉及地图服务选型与地图数据合规，不是纯后端工作 | 先不做；P01 的定位横幅降级为"点城市手选"，接口返回 `1004` 前先与前端确认 |
| 12 | `POST /auth/phone`（API-A02）**本期未实现** | 除 `code2session` 外还需新增手机号 AES-256-GCM 加密密钥（现有 `.env` 无此键），且"密钥放哪里、怎么轮换"是要单独决策的事 | 接口暂不暴露（404）；`hasPhone=false` 时前端不展示手机号入口。实现时需同时加 `MK_PHONE_AES_KEY` 与密钥管理说明 |
| 13 | `GET /user/overview`（API-A06）、`DELETE /user/account`（API-A08）**本期未实现** | A06 的 4 个计数跨订单/收藏/消息三域，A08 要校验进行中订单与未到账结算——这些模块都还不存在，现在写只能返回假结论 | A06 不暴露；A08 已挂路由但固定返回 `1001`「注销功能即将开放」，避免前端误以为成功 |
| 14 | 计数字段（`onSaleCount` / `soldCount` / `expiresIn` / `total` / 上传 `size`）一律用 `int` 而非 `long` | `JacksonConfig` 全局把 `Long` **与 `Long.TYPE`** 都序列化成字符串（BIGINT 主键防 JS 精度丢失），计数用 long 会变成 `"0"`，前端 `count > 0` 判断直接失效 | 见 §8.3 第 4 条硬约束；VO 里只有 `id` 类字段用 `Long`。**已由真库冒烟实测暴露并修正**：`SearchResult.total` 曾返回 `"3"` |
| 15 | 金额类型 `BigDecimal` **全局序列化为字符串**（两位小数） | §1.6 早就要求 `"45.00"`，但 Jackson 默认把 `BigDecimal` 输出成 JSON number，出现 `89.0` / `45.0`，前端 `toFixed` 漏一处就与页面其它金额不齐；number 参与计算还会引入浮点误差 | `JacksonConfig.MoneySerializer` 统一 `setScale(2, HALF_UP).toPlainString()`。**影响**：`/api/health` 回显的费率也变成字符串（内部接口，可接受）；未来若某处需要 number 型小数，别用 `BigDecimal` |
| 16 | 商品图片的 `width` / `height` 返回 `null` | P09 契约里 `images` 是 `string[]`（只有 URL），服务端拿不到原始尺寸；要补就得在上传时把宽高记进 `ct_product_image`，但那需要前端把 `upload` 返回的宽高一起提交，等于改契约 | 详情页 `images[].width/height` 为 `null`，前端用默认宽高比占位（列表用 `thumbUrl`，不受影响）。要精确占位就升级契约，把 `images` 改成对象数组 |
| 17 | 机审为**内置违禁词表**，未接微信内容安全接口 | 接 `msgSecCheck`/`mediaCheckAsync` 要 AppSecret 调额度、处理异步回调、加人工复审队列，是独立决策而非编码档能顺手做的 | 词表在 `ContentGuard`（约 40 条，只放明确该拦的，模糊词如"烟/酒/刀"一律不放，避免误杀）；匹配前做去空白/去符号/全角转半角/去零宽，堵住"枪 支""枪\\u200B支"这类绕过。命中返回 `1009` + `data.words`，**文案不回显违禁词** |
| 18 | 未登录访问商品详情**不累加浏览数** | UV 去重键是 `mk:pv:{pid}:{uid}`，匿名访问没有 uid 可做去重，直接计数会被爬虫刷到数字失真 | 详情接口对匿名请求跳过 UV 统计；已登录用户 30 分钟内重复进入只算一次，+1 走异步线程池（队列满则丢弃，不阻塞响应） |
| 19 | 上传接受 `webp` 但**统一转存为 jpg** | JDK 自带 `ImageIO` 不认 webp（安卓分享图常是 webp，不装依赖就只能拒收）；而目录里混多格式会让 nginx 的 content-type 与缓存策略都要额外配 | 引入 `com.twelvemonkeys.imageio:imageio-webp`（只读）解码后统一编码成 JPEG。同时引入 `metadata-extractor` 读 EXIF Orientation——**不按它转正，iPhone 竖拍的照片会全部躺倒**，这个 bug 只有真机拍照才复现 |
| 20 | 图片解码前先校验**像素总数**（上限 2400 万） | 5MB 的 PNG 可以解出 5 万×5 万（约 10GB 内存），`-Xmx512m` 下一个请求就能打死进程——这是压缩炸弹，不是理论风险 | `ImageProcessor` 先用 `ImageReader.getWidth/getHeight`（只读文件头）判断，超限返回 `1001` "图片尺寸过大"；不这么做的话「限制 5MB」形同虚设 |
| 21 | 订单号末 6 位是**进程内自增序号**，不是随机数；长度 22 位（示例已同步） | 单测实测：6 位随机在同一秒生成 1 万个时，期望碰撞约 50 次（生日问题）；3 位随机同秒 20 单碰撞率约 17%。下单高峰恰好是「同秒大量生成」，重试代价最高 | `BizNoGenerator` 用 `AtomicInteger`（起始随机，多实例错开）。单进程同秒严格不重复，跨实例由 `uk_order_no` 兜底。22 字符距微信 `out_trade_no` 32 位上限仍有富余 |
| 22 | **下单前会先查一次「同买家同商品的未支付单」**，命中则直接返回该单 | §1.7 写「直接 INSERT 捕 1062，不先 SELECT」。但第一次下单已把商品占成「交易中」，用户连点第二次会先撞 `2002 商品已下架`——明明是自己那笔单，却提示商品被抢走 | 唯一性仍由 `uk_product_active` 保证（并发抢单实测一成一败 3004）；这次查询只是**幂等快速路径**。若命中的单已超时，先关掉再走正常流程 |
| 23 | `POST /orders/{orderNo}/prepay` **每次都重新向微信下单**，不复用 `prepay_id` | 契约写「未过期则复用」。但复用仍要重新签名（`timeStamp` 必须是新的），而 SDK 只暴露「下单+签名」的合并方法；重新下单在微信侧对同一 `out_trade_no` 是幂等的（只刷新 `prepay_id`） | 每次调用一次 HTTP，换来「不持有过期 prepay_id」的确定性。实测同一订单重复调用返回新的 `package`，无副作用 |
| 24 | 支付回调在**金额不符时返回 `SUCCESS` 而非 500**；在**报文缺字段时返回 400** | 契约写「失败 HTTP 500 触发重推」。但金额不符是**确定性失败**，重推 8 次结果一样，只会刷满日志并推迟下一次真实通知；缺字段说明不是微信发的（或探测请求），按 500 会让微信当「我方故障」重推 | 金额不符 → 打 `ERROR ... action=MANUAL_REQUIRED`（走人工），回 `SUCCESS`；缺 header/body → 400；验签失败与「本地查不到该单」→ 500（前者可能是我们公钥配错，后者可能是订单事务未提交完，两者重推有意义） |
| 25 | `actions` 返回**全量状态机**，含档 5/6 才实现的 `UPLOAD_PROOF` / `APPLY_REFUND` / `VIEW_REFUND` / `HANDLE_REFUND` | `actions` 描述的是「这个人此刻在业务上能做什么」，不是「后端此刻实现了什么」。若按实现裁剪，每上线一档都要回头改这个枚举，反而更容易漏 | 档 4 期间这 4 个动作对应的接口尚未实现；小程序在档 5/6 才接这些按钮。已在 `TradeEnums.actionsOf` 注明 |
| 26 | 新增兜底状态：**钱到了但订单已取消** → 订单转 `REFUNDING`（`trade_status=5`, `pay_status=1`） | 买家在支付页停留 30 分钟、关单那一秒点了确认支付，微信侧可能已扣款。契约没定义这个组合（`trade_status=4` 且 `pay_status=1` 在状态机里不许出现） | `casPaidAfterCancel` 把它推进到「退款中」并打 ERROR 告警 + 给买家发「将原路退款」消息，由档 6 的退款流程接手。**钱不能丢**，也不假装没收到 |
| 27 | `settle_amount < 0.10` 时用 `2005 售价过低`，不是契约 O02 错误列表里的 `3301` | `3301 SETTLE_AMOUNT_TOO_LOW` 是**结算转账**阶段的错误（档 5），下单阶段还没到结算；对买家说「结算金额过低」他也不明白 | 下单阶段返回 `2005` + 「扣除服务费后卖家实收不足 ¥0.10」。正常配置下被 `mk.fee.min` 与动态下限挡住，这条只是配置被改坏时的兜底 |
| 28 | 超时订单关闭有**两条路径**：定时任务（60s）+ 请求时惰性关闭 | 用户付到一半直接关掉小程序，没有任何请求会触发关闭，商品会永远停在「交易中」 | 定时任务每 60s 扫一批（200 笔）保最终一致；`GET pay-status` 与 `POST prepay` 在发现过期时先**查微信确认没付**再关单——顺序反了会把刚付完款的订单关掉 |
| 29 | 结算**独立成域**（`ct_settlement` + `SettleStatus` 七态），不并进订单状态 | 订单在「确认收货」那一刻就终态了，而钱可能还没到：卖家要在微信里确认收款、可能 24h 不点、平台余额可能不足。塞进订单状态会出现「订单算不算完成」这种无解问题 | `SettleStatus`：0待转账 1转账中 2待卖家确认 3已到账 4失败重试 5转人工 6已过期。`apiName` 与 openapi 对齐（含 `TRANSFERING` 拼写，契约已发布不改） |
| 30 | **转账失败不回滚完成状态** | 钱晚到是运营问题，不是交易问题；回滚会让买家看到「确认收货失败」然后重试，反而更乱 | 确认收货三段式：事务内（订单 2→3 + 商品 2→3 + 建结算单）→ 事务外（调微信转账，HTTP 绝不进事务）→ 失败标「重试/转人工」。同一 `out_bill_no` 重试复用（微信幂等），只有微信把单关了才换号重发 |
| 31 | 商家转账**依赖「商家转账场景 ID」**，未配置时结算转人工 | `POST /v3/fund-app/mch-transfer/transfer-bills` 必须带 `transfer_scene_id`，且该场景要商户先在「商户平台-产品中心-商家转账」申请通过；SDK 0.2.17 无转账服务类，需手写 HTTP（但签名/验签仍用 SDK 的 HttpClient） | `WxPayGateway.transferEnabled()` = 支付开关 + 场景 ID 都齐才转，否则 `markManual`。新增 `.env` 键 `WX_TRANSFER_SCENE_ID` / `WX_TRANSFER_SCENE_INFO_TYPE` / `WX_TRANSFER_SCENE_INFO_CONTENT`（**待商户申请**，当前留空降级转人工，已由冒烟验证该链路） |
| 32 | 联系方式查看留痕**独立成 `ct_contact_view` 表**（`biz_type` + `biz_id`），不写进订单日志 | 「谁看了谁的号码」不是状态流转，也不该出现在双方可见的时间线上（知道对方刚看过自己号码易引发骚扰）；但争议举证又必须有据可查。用 `biz_type`（ORDER/WANTED）为档 6 求购复用 | `V3__contact_view.sql` 迁移建表；O07 每次查看写一行，留痕失败只记 ERROR 不拦用户（号码已解出，报错无收益） |
| 33 | 订单详情页的联系方式**只给脱敏号**（`138****8000`），完整号走 O07 | 契约 O06 的 `contact` 示例本身就是脱敏格式；「看一眼订单」不该泄露号码，「要联系对方」才留证据 | `detail` 返回 `maskPhone(...)`，完整号只能 `POST /orders/{orderNo}/view-contact`（支付后 + 留痕）。**注意详情页看的是「对方」**：买家→卖家留商品上的号，卖家→买家下单填的号（档 4 曾取反，只买家视角真点开订单才暴露） |
| 34 | 退款单**独立成域**（`ct_refund` + `RefundStatus` 六态），订单只留 `trade_status=5/6` 两个码 | 订单的「退款中」是一个码，但退款单自身有「等卖家 / 等仲裁 / 等微信到账」三个子阶段，塞进订单状态无法表达「买家在等谁」 | `RefundStatus`：0待卖家处理 1待仲裁 2退款中 3已退款 4已驳回 5已撤回。`active_flag` 生成列（处理中=1）保证一单一笔处理中退款（`uk_order_active`） |
| 35 | **退款失败不终结、转仲裁**（`REFUNDING → WAIT_ARBITRATE`），而不是标「已退款」 | 微信退款可能因余额不足、参数错失败；把「钱没退出去」挂在「退款中」等于假装在处理。且卖家拒绝退款也转仲裁——买家有异议不能让卖家单方面定生死 | 卖家同意 → 立即调微信退款（`out_refund_no=refund_no` 幂等），失败退回 `WAIT_ARBITRATE` 由客服介入；卖家拒绝 → 直接 `WAIT_ARBITRATE`。到账只认微信退款回调 `SUCCESS` |
| 36 | **卖家 48 小时不处理退款 → 自动同意** | 卖家一直不点「同意/拒绝」，买家不能永远卡在「待卖家处理」 | `OrderScanJob.autoAgreeRefunds` 每 60s 扫 `status=0 AND expire_time<=now`，默认同意退给买家（48h 不处理多半不想要了）。`mk.refund.handle.hours`（48）可配 |
| 37 | 求购**无资金、无回调**，只有「联系方式查看」一道频控（10 次/日） | 求购是「买家想买」的轻量供给，没有下单支付，唯一的隐私边界就是联系方式 | `WantedService.contact` 用 `RateLimiter`（`wanted-contact` 场景）+ 留痕 `ct_contact_view(biz_type=WANTED)` + `contact_count+1` 计入撮合统计。查看自己返回 `4004`，已失效返回 `4002` |
| 38 | 求购 `GET /wanted` 与 `GET /wanted/{id}` **免鉴权**（`@PublicApi` + `@CurrentUser(required=false)`），未登录也能逛 | 契约 W01/W02/W09 标「免鉴权」；求购广场要能吸引未登录用户浏览。但「是否本人」判断在未登录时恒 false | 广场/详情/角标免鉴权；发布/联系/解决/关闭/重发/我的需登录。`isMine` 由 `@CurrentUser(required=false)` 的 uid 与发布人比对得出，未登录为 false |
| 39 | 订阅关键词重复检测**新增唯一索引** `uk_user_type_keyword(user_id,type,keyword)`（V4 迁移） | 原 `uk_user_type_target(user_id,type,target_id)` 只能兜分类订阅（target_id 非空）；关键词订阅 target_id 为 NULL，MySQL 唯一键对 NULL 不冲突，重复订阅无法靠 1062 判重 | 两个唯一索引互补：分类由 `uk_user_type_target` 兜、关键词由 `uk_user_type_keyword` 兜，两类订阅都能「INSERT 捕 1062」幂等，与下单域 `uk_product_active` 同款纪律（先查后插有竞态） |
| 40 | M05 的 `settings` 去掉了契约示例里的 `wxEnabled`（按模板粒度开关） | P23 只有一个总开关，没有模板级 UI，留着 `wxEnabled` 是永远为空的死字段（M08 章节已声明删除，但 M05 示例是旧版未同步） | M05 内嵌 `settings` 与 M08 GET 同构：`{enabled, quietStart, quietEnd, dailyLimit}`，一次 M05 拿全，前端 P23 无需再调 M08 |
| 41 | `targetPath` 由服务端**反查业务对象**拼，失效返回 null | 契约要求「`bizType`+`bizId` 映射，失效目标返回 null」。但订单跳转需要 `orderNo`（业务单号），而 `ct_message.biz_id` 存的是订单主键 id，两者不一致，不能直接拼 | `MessageTargetResolver` 集中映射：ORDER/REFUND/SETTLE 反查 `ct_order` 取 `orderNo`，PRODUCT/WANTED 反查存在性后用 id 拼。查不到返回 null。小程序路径定稿后只改这一处 |
| 42 | AI 内部调用超时 **8s → 15s**（`AI_TIMEOUT_MS` 可配） | 契约写「内部 AI 调用 6.5s + 余量 = 8s」。但 glm-5.3-flash 默认带思考（`reasoning_content`，约 600-1300 token，**不支持 `thinking.type=disabled`**，传了报 400），本地实测 4.6~7.1s、ECS 实测 6.6~9.3s，8s 必超时导致 AI01 永远降级 | 服务端超时默认 15s；**契约的 8s 保留为「用户等待体验」上限**，由小程序侧请求超时控制。`max_tokens` 同步从 500 提到 2000（思考计入配额，500 被思考吃光 content 为空）。降级链路不受影响：超时仍回 200 + RULE 模板 |
| 43 | 管理端 AD14 审核通过语义收窄：**仅「已下架(1) → 在售(0)」** | 本项目发布即上架，没有「待审核」态；AD14 是抽检场景。契约原文「从不需审 → 在售」里「不需审」不是状态机里的码值 | `casProductStatus(id, 1, 0)`；AD17 恢复支持「已下架/违规下架 → 在售」两段 CAS；AD15 驳回对交易中(2)/已售出(3)拒绝（有资金在途，交易结束再处置） |
| 44 | AD24 仲裁结果映射：BUYER → **退款中(2)**（非"待卖家处理"）；SELLER → 已驳回(4) | 仲裁支持买家后若退回「待卖家处理」，卖家可再拒，死循环。仲裁是终审：支持买家 = 平台判定应退，直接推进退款中走微信退款；支持卖家 = 终审驳回 | `casRefundStatus(refundNo, 1, 2/4, remark)` + 写 `arbitrate_remark/arbitrate_time`；`ct_refund.arbitrate_by` 预留未填（操作留痕在 `ct_admin_log`）。AD25 重试：退款中(2) → 待仲裁(1) 转人工核查 |

### 6.2 参数键白名单（`sql/data.sql` 已落 42 条，摘关键 17 条）

`PUT /admin/configs/{key}` 只允许改这些键的**值**（键不存在返回 `9004`）。**后台不能新增键**——加键必须走 `sql/migrate/` 迁移脚本随发版上线，否则会出现"后台建了键、代码不读"的假配置。

| 键 | 类型 | 默认 | 影响 |
| --- | --- | --- | --- |
| `mk.fee.rate` | DECIMAL | `0.02` | 服务费率（向卖家收，≤0 免收） |
| `mk.fee.min` | DECIMAL | `0.50` | 最低服务费（费率>0 才生效） |
| `mk.fee.buyer.visible` | INT | `0` | 买家订单页是否展示服务费明细（0 隐藏 / 1 展示并标注"由卖家承担"）。**只影响展示，不影响任何金额** |
| `mk.order.pay.timeout.minutes` | INT | `30` | 支付超时关单（P06 倒计时来源） |
| `mk.order.auto.confirm.hours` | INT | `72` | 自动确认收货（O09 返回 `autoConfirmInSec`） |
| `mk.order.scan.interval.seconds` | INT | `60` | 关单/自动确认扫描间隔 |
| `mk.refund.handle.hours` | INT | `48` | 卖家处理退款时限（超时自动同意） |
| `mk.settle.retry.intervals` | STRING | `600,3600,21600` | 转账重试间隔（秒） |
| `mk.product.daily.limit` | INT | `10` | 单用户每日发布上限 |
| `mk.product.contact.daily.limit` | INT | `20` | 商品联系方式查看上限（`1005` 依据，与求购 10 次对称） |
| `mk.wanted.expire.days` | INT | `15` | 求购有效期 |
| `mk.wanted.contact.daily.limit` | INT | `10` | 求购联系方式查看上限（`4003` 依据） |
| `mk.alert.daily.limit` | INT | `3` | 订阅消息日上限 |
| `mk.ai.enabled` / `mk.ai.daily.limit` | BOOL/INT | `true` / `20` | AI 开关与限额（`6001`/`6002` 依据） |
| `mk.support.phone` / `mk.support.email` | STRING | — | 客服信息，经 `/configs/public` 下发 |
| `mk.site.agreement.version` | STRING | `v1.0` | 协议版本；**改它等于让全量用户重新同意**，后台需二次确认弹窗 |
| `mk.site.agreement.url` / `mk.site.privacy.url` | STRING | — | 协议与隐私政策地址，合规文案变更不用发版 |

**没有「最低标价」配置键，这是故意的**：最低标价 = `max(0.2, 最低服务费 + 0.1)`，由 `PlatformFeeCalculator.resolveLowerBound()` **动态算**。原项目把 `MIN_PRODUCT_PRICE` 写死成常量，改成抽佣后失效、下单才报错——这里从设计上禁止再出现常量。

**联动校验**（`PUT` 时强制）：调大 `mk.fee.min` 会抬高合法最低标价；若新值使 `fee.min + 0.1 > 当前在售商品最低价`，接口返回 `1001` 并提示"已低于 N 件在售商品的价格下限，请先处理或在生效前知悉"。同时**发布 / 编辑 / 上架 / 下单四个入口都要按新下限校验**（`onShelf` 与 `buy` 最易漏）。

### 6.3 缓存键一览

前缀统一 `mk:`（与 Redis db 3 的分配一致，ADR-004），**禁止无前缀键**。

| 键 | 内容 | TTL | 实现状态 |
| --- | --- | --- | --- |
| `mk:pv:{pid}:{uid}` | 详情页 UV 去重 | 30min | ✅ 已实现（未登录不计数，见偏差 18） |
| `mk:{uid}:upload:{yyyyMMdd}` | 上传每日配额（100 张） | 至次日 00:05 | ✅ 已实现 |
| `mk:{uid}:product-publish:{yyyyMMdd}` | 发布每日配额（`mk.product.daily.limit`） | 至次日 00:05 | ✅ 已实现 |
| `mk:{uid}:product-contact:{yyyyMMdd}` | 联系方式查看配额（`mk.product.contact.daily.limit`） | 至次日 00:05 | ✅ 已实现 |
| `mk:{uid}:login:{yyyyMMdd}` | 登录 IP 频控（60 次/小时） | 至次日 00:05 | ⬜ 待实现（当前按天，不按小时） |
| `mk:token:black:{jti}` | 退出登录黑名单 | = token 剩余有效期 | ✅ 已实现 |
| `mk:schools:list` | 学校分组 | 10min | ⬜ 不实现（偏差 10：走索引 <1ms，加缓存收益为负） |
| `mk:cats:{schoolId}` | 分类 + 在售数 | 5min | ⬜ 不实现（同上） |
| `mk:feed:{schoolId}:{catId}:{sort}` | 首页首屏 | 60s | ⬜ 不实现（v1 不开） |
| `mk:ai:{uid}:{date}` | AI 次数 | 至次日 00:05 | ⬜ 阶段 6 后段 |
| `mk:price:{schoolId}:{catId}` | 价格参考 | 6h | ⬜ 阶段 6 后段 |

**配额键统一格式为 `mk:{uid}:{scene}:{yyyyMMdd}`**，scene 是代码里的常量（`RateLimiter.SCENE_*`），
不允许调用方随意传字符串——散落的字面量会产生互不相干的键，配额被绕过。
`INCR` 与 `EXPIRE` 在同一个 Lua 脚本里完成，避免「自增成功、设过期前进程被杀」留下永不过期的键。

---

## 7. 决策结果（v1.1 · 已由产品确认）

> 初稿 9 项待确认，2026-10-25 全部定稿。下表是**最终结论 + 落地位置**，编码按此执行，不要再翻旧默认值。

| # | 议题 | 最终结论 | 落地位置 |
| --- | --- | --- | --- |
| 1 | 买家侧是否隐藏服务费 | **改为后台可配**：`mk.fee.buyer.visible`，当前值 **`0`（隐藏）**。开启后买家侧只多一行"平台服务费 ¥X（由卖家承担）"，`settleAmount` 恒不返回 | `data.sql` 键 + `OrderDetailVO` + `PublicConfig.feeVisibleToBuyer` |
| 2 | 退款时服务费怎么退 | **全额退**：`ct_refund.amount = ct_order.total_amount`，服务费一并退回，平台不收 | 退款单与订单金额恒等，**不加** `fee_refund` 字段 |
| 3 | 手机号 pepper 轮换 | **不轮换**，`MK_PHONE_PEPPER` 写死；更换即全部 `phone_hash` 失效 | `.env`（已生成，不可更换） |
| 4 | 商品联系方式查看限额 | **20 次/日**，并配置化为 `mk.product.contact.daily.limit`（求购侧 10 次/日） | `data.sql` 键 + 频控拦截器 |
| 5 | 提醒总开关存储 | **落库** `ct_user.alert_enabled`（不再用 Redis） | `sql/migrate/20261025_v1.1_*.sql` |
| 6 | 协议同意状态存储 | **落库** `ct_user.agreement_version` + `agreement_time`；版本源 `mk.site.agreement.version` | 同上 + `UserService.acceptAgreement()` |
| 7 | 卖家提醒频率 | 即时成单提醒 + 每日 1 次汇总（21:00） | 提醒任务 cron |
| 8 | 学籍核验 | **不做**，仅微信手机号 + 学校自选；文案不得出现"已认证学生" | — |
| 9 | 号码隐私（虚拟号） | **不做**，`view-contact` 直接返回真实号码 | — |

### 7.1 v1.1 变更对编码的强制要求

1. **配置读一次就够**：`ConfigService` 用 `ConcurrentHashMap` 缓存 + `ct_config` 更新后广播失效（单机单体，直接清 Map 即可）。**不要在 10 个 Service 里各写一遍读库**——原项目就是这么散掉的，改配置要重启三个地方。
2. **`Boolean` 类型配置禁止用 `Boolean.parseBoolean()` 解析**：它把 `"1"` 解析成 `false`。本项目布尔配置统一 `"1"/"0"` 或 `"true"/"false"` 双兼容：`"1".equals(v) || "true".equalsIgnoreCase(v)`。`mk.fee.buyer.visible` 直接用 `INT` 即可绕开，但 `mk.ai.enabled` 是 `BOOL` 且历史值是 `"true"`，两套都要能读。
3. **`settleAmount` 对买家的裁剪写在 VO 组装层，不写在 SQL**：万一以后加导出/对账，SQL 层裁剪会把数据也裁掉。
4. **协议版本校验放在登录后第一个业务请求**（用拦截器），不是每个接口都查库：`ct_user.agreement_version` 随 token 缓存在服务端会话上下文（token 里塞 `agv` 声明，改版本时 token 里的旧值天然失效，不需要主动踢人）。

---

## 8. 阶段 6 落地清单

### 8.1 Controller 骨架（C 端 13 个 + 后台 1 组）

| Controller | 路径 | 接口数 | 依赖模块 |
| --- | --- | --- | --- |
| `AuthController` | `/auth` `/user` | 9 | auth, school |
| `SchoolController` | `/schools` | 3 | school |
| `CategoryController` | `/categories` | 1 | catalog |
| `ProductController` | `/products` `/favorites` | 14 | catalog, alert, ai |
| `UploadController` | `/upload` | 1 | common |
| `OrderController` | `/orders` | 11 | trade, payment, settlement |
| `PaymentController` | `/payment` | 3 | payment |
| `RefundController` | `/refunds` | 5 | refund（payment 内） |
| `SettlementController` | `/settlements` | 4 | settlement |
| `WantedController` | `/wanted` | 9 | wanted, alert |
| `MessageController` | `/messages` `/subscriptions` | 10 | message, alert |
| `AiController` | `/ai` | 3 | ai |
| `ConfigController` | `/configs` | 1 | common（读 `ct_config`） |
| `admin/*`（9 个） | `/admin` | 41 | 全部（只读为主） |

### 8.2 编码顺序（按"能跑通的最小闭环"排）

1. **公共层**：✅ `ApiResult`、`ErrorCode`、`BizException`、`GlobalExceptionHandler`、`JwtUtil`、游标编解码 `CursorCodec`、`@CurrentUser` 解析器、`AuthInterceptor` + `@PublicApi`、`TokenBlacklist` —— 这层不稳，后面全是返工。
2. **登录 + 选校 + 分类 + 学校**：✅ 已交付 A01/A03/A04/A05/A07/A09、S01/S03、P01（9 个接口），实测 22 项冒烟全过 → 小程序能进首页。
3. **发布 + 上传 + 列表 + 详情**：✅ 已交付 U01、P02/P03/P04/P05/P06/P07/P08/P09/P10/P11/P12/P13（13 个接口），47 项单测 + **101 项真库冒烟全过** → 有数据可看、可收藏、可分享加权。
4. **下单 + 支付 + 回调 + 列表/详情**：✅ 已交付 O01/O02/O03/O04/O05/O06/O08/O11 + PY01（9 个接口），60 项单测 + **90 项真库冒烟全过**（含真实调微信预支付/查单：返回 `PARAM_ERROR 无效的openid` 与 `ORDER_NOT_EXIST`，均为**签名通过后的业务错**，证明商户三件套有效）→ 交易主链路通。
5. **凭证 + 确认收货 + 结算 + 收入页**（O09/O10、ST01~ST04）→ 钱能到账。
6. **退款 + 仲裁**（R01~R05、AD22~25）→ 兜底闭环。
7. **求购 + 消息 + 提醒**：✅ 已交付 W01~W09（档 6 完成）+ M01~M09（档 7 完成，共 10 个操作：消息 M01~M04 + 订阅/提醒/额度 M05~M09），106 项单测 + **36 项真库冒烟全过**（含 V4 订阅关键词唯一索引迁移）→ 留存功能闭环。
8. **AI + 后台其余**：✅ 已交付 AI01~AI03 + AD01~AD41（44 个接口，档 8 完成），112 项单测 + **31 项真库冒烟全过**（含真调火山 AI 生成成功、双向越权拦截、登录锁定、费率边界校验）→ **后端 C 端 + 管理端全量收官**。

每完成一档立即联调（小程序 + Postman），**不留"全部写完再联调"**。

### 8.3 技术栈基线（2026-10-25 已实测，非推断）

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Java | **17**（release=17） | 本机 17.0.19、服务器 17.0.20.1、镜像 `eclipse-temurin:17-jre-jammy` |
| Spring Boot | **3.5.16** | parent；**不升 4.x**（见 ADR-007） |
| mybatis-spring-boot-starter | **3.0.4** | 官方声明支持 Boot 3.2–3.5；4.x 适配未发布 |
| springdoc-openapi-starter-webmvc-ui | **2.8.6** | 仅 `dev` profile 开启 |
| mysql-connector-j | 由 parent 管理 | `runtime` |
| wechatpay-java | **0.2.17** | 纯 Java SDK，无 Spring 依赖，JDK 17 无障碍 |
| 连接池 | **HikariCP** | Spring Boot 默认；**不引 Druid**（`druid-spring-boot-4-starter` 在 Central 不存在，且省 1 份内存） |
| 构建 | Maven 3.9.9 + `<maven.compiler.release>17</maven.compiler.release>` | 不用 `source/target` |

**实测已通过**（最小工程）：`mvn package` 无冲突 → 启动 **1.97 s** → Tomcat 10.1.55 → `jakarta.validation` 生效（非法入参 400）→ records / sealed / 文本块 / `instanceof` 模式匹配全部正常。

**三条编码硬约束**：

1. **全部 `jakarta.*`**。`javax.servlet.*`、`javax.validation.*`、`javax.annotation.*` 一出现，几乎肯定是复制了旧项目代码或 IDE 补错了 import，编译期就会炸。
2. **不能用 `switch` 模式匹配**（`case Ok ok ->` 这种）。它在 JDK 17 **仍是预览特性**，实测编译报"是预览功能，默认情况下禁用"。也不要靠 `--enable-preview` 绕过：class 文件会带预览标记，运行时缺参数就是 `UnsupportedClassVersionError`，且只有部署时才暴露。用 `instanceof` 模式匹配替代。同理 `record patterns`、虚拟线程、字符串模板在 17 都不可用。
3. **healthcheck 用 `/actuator/health/liveness`**，不能用 `/actuator/health`。实测后者在 DB/Redis 不通时返回 **DOWN**，拿它做容器健康检查会导致"依赖抖一下、应用连环重启"。

4. **计数字段用 `int`，只有主键用 `Long`**。`JacksonConfig` 把 `Long` 全局序列化成字符串（BIGINT 主键超 JS 安全整数），如果 `onSaleCount` / `soldCount` / `expiresIn` 也写成 `long`，响应里会变成 `"0"` 字符串，前端 `count > 0` 静默失效。这条在阶段 6 第 2 天实测踩到（`/categories` 的 `onSaleCount` 返回 `"0"`），单测测不出来，只有真接口才暴露。

5. **新增接口默认需要登录**，免鉴权必须显式标 `@PublicApi`。漏标的后果只是"多要求一次登录"，漏掉鉴权的后果是"任何人读别人的订单"，所以是 fail-closed。`@PublicApi` 接口带坏 token 也照常放行（清了本地 token 的用户仍能浏览学校与分类）。

6. **金额一律 `BigDecimal`，全局序列化成 `"45.00"` 字符串**。`JacksonConfig.MoneySerializer` 统一 `setScale(2, HALF_UP).toPlainString()`。这条是契约 §1.6 的硬要求，实测踩到两次：`origPrice` 返回 `89.0`、`priceOnFavorite` 返回 `45.0`——都是 Jackson 默认把 `BigDecimal` 输出成 JSON number。**不要为了省事把金额写成 `double` 或 `String` 字段**：前者算钱有误差，后者会把校验责任推给每个调用方。

7. **金额与状态校验必须在服务端现算，不能信任请求体**。价格下限每次调 `ConfigService.minProductPrice()`（运营改费率后老商品下单也要按新下限校验），状态变更一律 `WHERE status = ?` 的 CAS，影响 0 行回 `3002`。发布/编辑/上架/下单**四个入口**都要比价格下限——`onShelf` 最易漏，实测冒烟里就是靠"下架→上架"这一步发现了 `selectHeader` 少查 `price` 列导致上架永远失败。

### 8.4 阶段 6 首日的两件事（工具链已提前验完，不用重做）

1. ~~**JDK 17 编译**~~ → ✅ **2026-10-25 已实测通过**（`mvn package` + 启动 + jakarta 校验 + JDK 17 语法边界），结论见 §8.3。首日不必再重复验证工具链，直接建 `cm-parent` 多模块骨架。

2. **`PlatformFeeCalculator` 单测**：纯静态类，无 Spring 依赖，先把"费率 0 / 最低费 / 标价小于最低费 / 两位小数进位"四类用例钉死，它是资金正确性的地基。

### 8.5 验收口径（阶段 7 用）

| 类别 | 用例 | 期望 |
| --- | --- | --- |
| 并发下单 | 2 个用户同时点同一商品 | 1 成功 1 报 `3004`，商品只有 1 个有效单，无脏数据 |
| 支付幂等 | 同一回调重放 3 次 | 订单只推进 1 次，`ct_payment` 1 行，消息只发 1 条 |
| 金额守恒 | 任意订单 | `total_amount = platform_fee + settle_amount`（DB CHECK 兜底） |
| 超时关单 | 改 `pay_expire` 为过去 → 跑任务 | 订单取消、商品回在售、预支付关闭 |
| 自动确认 | 改 `auto_confirm_time` 为过去 | 订单完成 + 结算单生成（`confirm_type=AUTO`） |
| 退款并发 | 同一订单连点两次申请 | 1 笔成功 1 笔 `3201` |
| 越权 | 卖家调 `POST /orders/{orderNo}/confirm` | `1003` |
| 数据边界 | 传 `schoolId` 请求体 | 被忽略，仍按 token 的学校过滤 |
| 降级 | 断开 AI / Redis | 发布仍成功，AI 走模板，限流放行 |
| 服务费开关 | `mk.fee.buyer.visible` 0 → 1 | 买家详情多出 `platformFee` + `feeBearer=SELLER`，`settleAmount` 仍为 `null`；`totalAmount` 不变 |
| 提醒开关 | 关开关后触发上新/降价提醒 | 订阅类不推，但"待确认收货"照发；`ct_user.alert_enabled=0` 落库 |
| 协议升版 | 改 `mk.site.agreement.version` | 老用户下次请求 `1107`/弹协议，重认后落新版本与时间 |

### 8.6 上线前置：v1.1 数据库变更（必须先于代码）

代码里会读写 `ct_user.alert_enabled` 等三列，**列不存在会直接 500**。上线顺序固定为：

1. 备份（`mysqldump campus_market`）。
2. 执行 `sql/migrate/20261025_v1.1_fee_visible_user_flags.sql`（幂等，可重复跑；自检应回显 42 条配置 / 3 列）。
3. 再发代码。

新建库直接跑 `sql/schema.sql` + `sql/data.sql` 即含全部变更，**不要再跑 migrate**（跑了也无害，脚本幂等）。

---

**文档结束 · v1.2（2026-10-25 商品域落地后修订）· 9 项决策已定稿 · 编码进度：3/8 档**
**下一步：档 4「下单 + 支付 + 回调」（O01~O06、PY01），这是第一次动钱，先跑通「下单锁价 → 唤起支付 → 回调推进 → 前端补偿查单」再往下写。**
