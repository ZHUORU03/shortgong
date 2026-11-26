# 二手商品微信商家支付流程迁移方案（MagicSenior → campus-market）

- 状态：**待确认（本阶段不改任何业务代码）**
- 版本：v1.0 / 2026-10-27
- 源项目：`/Users/lx/IdeaProjects/magic-senior`
- 目标项目：`/Users/lx/IdeaProjects/campus-market`
- 已确认决策：迁移范围 = **整套支付链路重构**；授权触发点 = **发布闲置前强门槛**；转账场景 = **1005 佣金报酬**；降级 = **保留「需收款人确认」模式兜底**

---

## 1. 调研结论（先看这 6 条）

1. **不是从零迁移**：campus-market 已具备微信支付 V3 JSAPI 预支付、查单补偿、关单、全额退款、支付/退款回调验签解密、结算转账、收入页与确认收货链路；缺的是「免确认收款授权」及与之配套的钱包表与回调入口。
2. **同一套商户身份**：两项目小程序 AppID 均为 `wx58e0b2c3308470af`，商户号均为 `1707684859`，因此授权关系理论上可复用；但商户后台开通状态、APIv3Key、证书需以目标项目 `deploy/certs` 为准。
3. **证书无需迁移**：campus-market 已在 `deploy/certs/` 持有 `apiclient_key.pem`、`apiclient_cert.pem`、`pub_key.pem`（权限 600）；MagicSenior 配置里是 `REPLACE_WITH_*` 占位值 + Windows 路径 `D:/aZLY/certs/*.pem`，仓库内无可用证书。
4. **SDK 路线不同，不可整类复制**：MagicSenior 是手写 RSA-SHA256 签名 + `RestTemplate`；campus-market 用官方 `wechatpay-java 0.2.17` 并已切「微信支付公钥」模式（`RSAPublicKeyConfig`）。迁移应把授权/免确认转账能力补进 [WxPayGateway.java](file:///Users/lx/IdeaProjects/campus-market/server/cm-app/src/main/java/com/campusmarket/app/module/trade/pay/WxPayGateway.java)，复用其 `HttpClient`、签名/验签与下划线 POJO，而不是引入第二套签名实现。
5. **最大适配点是场景报备字段**：MagicSenior 的 1005 场景要求「岗位类型」「报酬说明」两个 `transfer_scene_report_infos`；campus-market 当前只支持一组 `transfer-scene-info-type/content`，必须扩展为可配置多组。
6. **整套重构的真实成本在订单/交易状态机与退款/超时链路**：campus-market 现有状态为「待支付→待确认→已完成」，MagicSenior 为「0 待支付→1 已支付→7 已交付→2 已完成 + 15 分钟超时释放 + 审核不通过退款」。既然选择整套重构，需要统一状态机、建单幂等、超时任务与退款触发点，不能只搬授权代码。

---

## 2. MagicSenior 支付全流程梳理

### 2.1 主链路（二手商品）

| 环节 | 关键动作 | 状态变化 |
| :--- | :--- | :--- |
| 发布 | 校验用户资料、**校验转账授权已生效**（`transfer_auth_status='2'`） | 商品上架 |
| 下单 | 创建交易单（`ms_market_trade`，`trade_status=0` 待支付）+ 统一订单（`order_status=WAIT_PAY`），占用商品 | 商品→交易中 |
| 支付 | `POST /campus/payment/jsapi/create` 生成 `prepay_id`；小程序 `uni.requestPayment`；回调 `/campus/notify/payment` 验签解密、金额核对、CAS | 交易 0→1，订单 `WAIT_PAY→WAIT_CONFIRM` |
| 交付 | 卖家标记已交付（`trade_status=7`） | 等待买家确认 |
| 确认收货 | `POST /campus/market/confirmReceive/{id}`：事务内交易 7→2、订单 `FINISHED`、建结算单；事务外发起转账（失败不回滚） | 交易 2，结算单待转账 |
| 结算转账 | 已授权 → `transfer-bills/transfer`（免确认）；未授权 → `transfer-bills`（需确认，返回 `package_info`） | 结算：待转账→转账中/待确认→已到账 |
| 自动确认 | 交付后超时（`auto-confirm.hours`）由任务自动确认收货 | 同确认收货 |

### 2.2 异常链路

- **支付超时**：`MarketTimeoutTask` 扫描超时未支付交易（默认 15 分钟），关微信单 → 交易 3 取消 → 商品回到在售。
- **审核不通过/取消**：若已支付则整单退款（`POST /campus/payment/refund`），退款回调 `/campus/notify/refund` 落库，交易 4/5。
- **转账失败**：失败不回滚「已完成」；按错误码分流重试或转人工；24h 未确认收款微信关单后**换号重发**。

### 2.3 授权链路（免确认收款的核心）

1. 卖家在小程序触发授权：先查 `GET /campus/market/transferAuthStatus`；
   - `2 已授权` → 直接通过；
   - `1 授权中` → 先 `POST /campus/market/transferAuthStatus/reset` 再重新发起；
   - `0 未授权` → `POST /campus/transferAuth/init`。
2. 后端 `initTransferAuth`：校验钱包与 openid → 调 `POST /v3/fund-app/mch-transfer/user-confirm-authorization`，生成 `outAuthorizationNo = AUTH+时间戳+UUID`，状态置 1，返回 `package_info`。
3. 小程序调 `wx.requestMerchantTransfer({ mchId, appId, package })` 拉起微信授权页。
4. 微信异步通知 `/campus/transferAuth/notify`：验签解密 → 按 `out_authorization_no` 找钱包 → `TAKING_EFFECT` 写 `authorization_id` 并置 2；`CANCELLED/FAIL` 重置 0。
5. 结算时读取钱包 `authorization_id`：有值走 `transfer-bills/transfer`（免确认），无值走 `transfer-bills`（需确认）。

### 2.4 关键代码位置（源项目）

- 网关：[WechatPayV3Client.java](file:///Users/lx/IdeaProjects/magic-senior/MS-backend/MagicSenior-campus/payment/src/main/java/com/magicsenior/campus/payment/support/WechatPayV3Client.java)
- 支付服务：[CampusPaymentServiceImpl.java](file:///Users/lx/IdeaProjects/magic-senior/MS-backend/MagicSenior-campus/payment/src/main/java/com/magicsenior/campus/payment/service/impl/CampusPaymentServiceImpl.java)
- 回调控制器：[CampusNotifyController.java](file:///Users/lx/IdeaProjects/magic-senior/MS-backend/MagicSenior-campus/notify/src/main/java/com/magicsenior/campus/notify/controller/CampusNotifyController.java)
- 授权服务：[CampusTransferAuthServiceImpl.java](file:///Users/lx/IdeaProjects/magic-senior/MS-backend/MagicSenior-campus/settlement/src/main/java/com/magicsenior/campus/settlement/service/impl/CampusTransferAuthServiceImpl.java)
- 结算执行：[AdminSettlementManageServiceImpl.java](file:///Users/lx/IdeaProjects/magic-senior/MS-backend/MagicSenior-campus/settlement/src/main/java/com/magicsenior/campus/settlement/service/impl/AdminSettlementManageServiceImpl.java)
- 小程序：`MS-ui-app/utils/transfer-auth.js`、`api/payment/index.js`、`pages/payment/confirm.vue`
- 设计文档：`Document/二手商品交易转账全链路文档.md`

---

## 3. 配置 / 密钥 / 证书 / 依赖清单

### 3.1 配置参数对照（已脱敏，不记录明文密钥）

| MagicSenior（`campus.wechat.pay.*`） | campus-market（`cm.pay.*` / 环境变量） | 现状 | 处理 |
| :--- | :--- | :--- | :--- |
| `mchId` | `WX_MCH_ID` / `cm.pay.mch-id` | 已配置 `1707684859` | 复用 |
| `mchSerialNo` | `cm.pay.mch-serial-no` | 已配置 | 复用（以商户平台证书序列号为准） |
| `apiV3Key` | `cm.pay.api-v3-key` | 已配置 | 复用（勿改，改了历史回调无法解密） |
| `merchantPrivateKeyPath` | `cm.pay.private-key-path` | `deploy/certs/apiclient_key.pem` | 复用 |
| `merchantCertPath` | `cm.pay.cert-path` | `deploy/certs/apiclient_cert.pem` | 复用 |
| `publicKeyPath` / `publicKeyId` | `cm.pay.public-key-path` / `public-key-id` | `deploy/certs/pub_key.pem` + 公钥 ID | 复用（公钥模式） |
| `jsapiNotifyUrl` | `WX_PAY_NOTIFY_URL` | `https://hyfastservice.com/mk/api/payment/notify` | 复用 |
| `refundNotifyUrl` | `WX_REFUND_NOTIFY_URL` | `.../payment/refund/notify` | 复用 |
| `transferNotifyUrl` | `WX_TRANSFER_NOTIFY_URL` | `.../settlement/notify` | 复用 |
| `transferAuthNotifyUrl` | **缺失** | — | **新增** `WX_TRANSFER_AUTH_NOTIFY_URL=.../payment/transfer-auth/notify` |
| `transferSceneId` | `WX_TRANSFER_SCENE_ID` | 空 | 填 `1005` |
| `transferSceneReportInfos`（两组） | 仅一组 `WX_TRANSFER_SCENE_INFO_TYPE/CONTENT` | 不足 | **扩展为多组**（见 5.5） |
| `queryFromWechatWhenPaying` | 无对应 | 现有 `payStatus` 逻辑已「先查微信」 | 无需迁移 |
| `appId` | `WX_APPID` / `cm.wechat.appid` | 已配置 | 复用；小程序侧需新增常量 |

### 3.2 密钥与证书

- 两项目同商户号同 AppID，**不迁移**任何密钥文件；campus-market 证书三件套已就位。
- MagicSenior 的 `apiV3Key`、商户私钥、公钥均为占位或不在仓库，**禁止**从源项目复制到目标项目或写入文档。
- 文档与代码中一律使用 `<REDACTED>` 占位；证书内容不得输出到日志。

### 3.3 依赖

- MagicSenior：payment/settlement 模块 **无第三方微信 SDK**，手写 RSA + `RestTemplate`。
- campus-market：`com.github.wechatpay-apiv3:wechatpay-java 0.2.17`（父子 POM 已管理版本），**本次不需要新增任何 Maven 依赖**。
- 结论：迁移只需在现有 SDK 的 `HttpClient` 上补两个 HTTP 接口（授权申请、授权查询/免确认转账），不引入新依赖。

---

## 4. campus-market 现状评估

### 4.1 技术栈

- JDK 17 + Spring Boot 3.5.16 + MyBatis 3.0.4 + MySQL + Redis + Flyway；`server` 下 `cm-common`、`cm-app` 两个模块。
- 小程序为原生（`miniprogram/`），非 uni-app；管理后台 `admin/`（Vue）。
- 鉴权：`@PublicApi` 标记匿名接口，统一 `Result` 包装；回调接口必须返回微信规定的裸 `{"code":"SUCCESS"}`。

### 4.2 支付相关代码地图

| 能力 | 现有实现 | 缺口 |
| :--- | :--- | :--- |
| JSAPI 预支付/查单/关单/退款/回调验签 | [WxPayGateway.java](file:///Users/lx/IdeaProjects/campus-market/server/cm-app/src/main/java/com/campusmarket/app/module/trade/pay/WxPayGateway.java) | 无授权、无免确认转账、报备字段仅一组 |
| 支付业务（幂等、金额核对、CAS） | [PayService.java](file:///Users/lx/IdeaProjects/campus-market/server/cm-app/src/main/java/com/campusmarket/app/module/trade/pay/PayService.java)、`PaymentNotifyController.java` | 无 `appid/mchid` 校验分支（当前仅金额核对） |
| 结算（建单/转账/重试/同步/回调） | [SettlementService.java](file:///Users/lx/IdeaProjects/campus-market/server/cm-app/src/main/java/com/campusmarket/app/module/trade/settle/SettlementService.java)、`SettlementNotifyController.java` | `transfer()` 只调 `createTransfer`（需确认），无授权模式分支 |
| 订单状态机 | `OrderService.java`、`TradeEnums.java` | 状态为「待支付→待确认→已完成」，与 MagicSenior 的 0/1/7/2 不一致 |
| 退款 | `RefundService` / `RefundMapper`（六态 + `active_flag`） | 已完整，重构只需对齐触发点 |
| 小程序支付 | `pages/order-confirm` → `wx.requestPayment`；`pages/pay-result` 轮询 | 无授权页/授权工具；无 `mchId/appId` 常量 |
| 收入页 | `pages/my-income`（`/settlements`、`sync`） | 无授权入口/授权状态展示 |
| 数据库 | `ct_payment`、`ct_refund`、`ct_settlement`、`ct_user`（含 openid） | **无钱包表/授权字段** |

### 4.3 能力矩阵

| 能力 | MagicSenior | campus-market | 结论 |
| :--- | :--- | :--- | :--- |
| JSAPI 支付 | 有（手写签名） | 有（官方 SDK） | 保留并重构入口 |
| 退款 | 有 | 有 | 保留 |
| 支付回调 | 有 | 有 | 保留，补 `mchid/appid` 校验 |
| 结算转账（需确认） | 有 | 有 | 保留为兜底 |
| 免确认收款授权 | 有 | **无** | 本次核心新增 |
| 免确认转账 | 有 | **无** | 本次核心新增 |
| 钱包/授权状态表 | `ms_user_wallet` | **无** | 新增 `ct_user_wallet` |
| 授权回调 | 有 | **无** | 新增接口 + 配置 |

---

## 5. 兼容性与适配点

1. **签名实现不兼容**：官方 SDK 已封装签名/应答验签；新增接口必须走 `gateway.call(...)` 风格，禁止复制 `WechatPayV3Client`。
2. **响应反序列化**：SDK 内部 Gson 不开字段策略，新增授权/转账 POJO 必须用**下划线字段名**（`out_authorization_no`、`package_info`、`authorization_id`）。
3. **注解体系不同**：MagicSenior 用 `@Anonymous`；campus-market 用 `@PublicApi`，回调控制器需沿用后者并返回裸 `{"code":"SUCCESS","message":"成功"}`。
4. **配置命名不同**：统一收敛到 `cm.pay.*` + `WX_*` 环境变量，不引入 `campus.wechat.pay.*` 双份配置。
5. **场景报备字段（必改）**：把 `transferSceneInfoType/Content` 单组配置升级为有序多组（建议 `cm.pay.transfer-scene-report-infos: [{info_type, info_content}]` 或逗号分隔的 `type:content` 列表），`createTransfer` / `createTransferBillWithAuth` 共用同一构建方法；1005 场景固定两组：「岗位类型=校园服务」「报酬说明=校园闲置交易货款」。
6. **转账模式并存**：`authorization_id` 存在走免确认；否则走需确认（保留现有 `WAIT_USER_CONFIRM`/`package_info` 链路与 24h 换号重发）。
7. **状态映射**：微信 `TransferState` 9 态保持不变；campus-market `SettleStatus` 6 态可继续承载（免确认模式下大部分单子直接 `PROCESSING→SUCCESS`，`WAIT_CONFIRM` 仅在兜底模式出现）。
8. **前端形态不同**：MagicSenior 是 uni-app `uni.requestPayment` + `utils/transfer-auth.js`；campus-market 是原生小程序，需新建 `miniprogram/utils/transfer-auth.js` 并改为 `wx.requestPayment` / `wx.requestMerchantTransfer`。
9. **AppID/商户号暴露**：小程序 `wx.requestMerchantTransfer` 需要 `mchId` 与 `appId`；建议在 `miniprogram/utils/config.js` 增加常量（与 MagicSenior 一致），或由 `/app/config` 下发（二选一，见决策 D7）。
10. **状态机重构（本次范围）**：MagicSenior 交易 0/1/7/2 与 campus-market 现有订单状态需要一张映射表；建议以现有 `TradeEnums.Status` 为准做等价映射（待支付→1 已支付→2 已交付→3 已完成），避免库内码值迁移。

---

## 6. 前置条件与待补充清单

### 6.1 商户侧（必须人工确认）

- [ ] 商户平台已开通「商家转账」产品，场景 `1005 佣金报酬` 已报备通过（含两个报备字段）。
- [ ] JSAPI 支付、退款权限正常；APIv3Key 与商户私钥匹配。
- [ ] 回调域名 `hyfastservice.com` 已备案且 HTTPS 可用；`/mk/api/payment/transfer-auth/notify` 可外网访问。
- [ ] 商户平台 IP 白名单包含生产出口 IP。
- [ ] 测试用买家/卖家微信号已实名，且为小程序体验成员/正式用户。

### 6.2 待补充依赖

- 无新增 Maven/npm 依赖。

### 6.3 待配置环境变量

- [ ] `WX_TRANSFER_SCENE_ID=1005`
- [ ] `WX_TRANSFER_SCENE_REPORT_INFOS`（两组：岗位类型 / 报酬说明）
- [ ] `WX_TRANSFER_AUTH_NOTIFY_URL=https://hyfastservice.com/mk/api/payment/transfer-auth/notify`
- [ ] 小程序侧 `mchId=1707684859`、`appId=wx58e0b2c3308470af`

### 6.4 待调整代码模块

| 模块 | 文件 | 调整 |
| :--- | :--- | :--- |
| 数据库 | 新增 `V8__transfer_auth.sql` | `ct_user_wallet`；`ct_settlement` 增加 `transfer_mode`、`authorization_id` |
| 网关 | `WxPayGateway.java` | 多组报备、`createTransferAuthorization`、`queryTransferAuthorization`、`createTransferBillWithAuth`、授权通知解析 |
| 授权域 | 新增 `TransferAuthService` / `TransferAuthController` / `TransferAuthNotifyController` / `UserWalletMapper` | 授权状态机、回调、查询/重置 |
| 结算 | `SettlementService.java` | 读取钱包授权，选择免确认/需确认；失败分流补充授权相关错误码 |
| 订单 | `OrderService.java`、`TradeEnums.java` | 与 MagicSenior 状态机对齐（含超时释放、确认收货后结算顺序） |
| 支付 | `PayService.java`、`PaymentNotifyController.java` | 补 `mchid/appid` 校验；预支付前校验 openid |
| 退款 | `RefundService`（现状已完整） | 对齐「审核不通过/取消」自动退款触发点 |
| 小程序 | `miniprogram/utils/transfer-auth.js`（新增）、`pages/publish/index.js`、`pages/my-income/index.js`、`utils/config.js` | 发布前强门槛、授权入口、状态轮询 |
| 配置 | `application.yml`、`deploy/.env.example` | 新增授权回调与多组报备配置 |

### 6.5 文档同步（编码前必须完成，用户规则 DDD）

- [ ] `Task.md` 增加迁移任务行（⏳）
- [ ] `document/design/…` 增加本方案
- [ ] `document/api/06_接口设计说明书…` 增加授权接口与错误码
- [ ] `document/database/…` 增加 `ct_user_wallet` 与 `ct_settlement` 新字段
- [ ] 若存在 `Frontend.md`/`Backend.md` 等价文档，同步更新

---

## 7. 分阶段实施方案

> 原则：先加后改、可开关、每阶段可独立回滚；数据库变更只做**新增**（不删列、不改码值语义）。

### Phase 0：基线冻结与配置补齐（不改业务逻辑）

- 操作：打 tag/记录基线 commit；补齐 6.3 环境变量到 `deploy/.env.example`（值留空）；确认商户 1005 场景已开通；完成 6.5 文档更新。
- 风险：配置写错导致启动失败（`cm.pay.enabled=true` 缺字段会 fail-fast，这是预期行为）。
- 验证：`cm.pay.enabled=false` 启动通过；`enabled=true` 时日志打印支付已启用且无缺失配置告警。

### Phase 1：数据库迁移 `V8__transfer_auth.sql`

- 操作：新增 `ct_user_wallet`（见附录 B）；`ct_settlement` 增加 `transfer_mode varchar(16)`、`authorization_id varchar(64)`；为存量卖家按 `ct_user.openid` 惰性建钱包（首次授权时 upsert，不做批量回填）。
- 风险：唯一键冲突（`uk_user`）；NULL 唯一键多行问题（MySQL 允许，需在业务上保证单用户单行）。
- 验证：Flyway 重复执行幂等；`SHOW CREATE TABLE` 核对；存量订单/结算查询不受影响。

### Phase 2：网关扩展（`WxPayGateway`）

- 操作：
  - 报备信息改为多组（`List<ReportInfo>`），1005 默认两组，保持单组配置向后兼容；
  - 新增 `createTransferAuthorization(outAuthorizationNo, openid)` → `package_info` / `authorization_id`；
  - 新增 `queryTransferAuthorization(outAuthorizationNo)`；
  - 新增 `createTransferBillWithAuth(outBillNo, openid, amount, remark, authorizationId)`；
  - 新增 `parseTransferAuthNotify(...)`（下划线 POJO）。
- 风险：接口字段名拼错会被 Gson 静默解析为 null；授权接口频率限制。
- 验证：单测/`curl` 对沙箱或真实商户发起授权，确认返回 `package_info`；日志不含敏感信息。

### Phase 3：支付域重构（`PayService` / 回调 / 超时）

- 操作：预支付前校验 `openid`；回调补 `mchid/appid` 校验与金额核对顺序；统一「先查微信再关单」；对齐超时关单与退款触发点；错误码沿用 `3101/3103/3204`。
- 风险：回调重复/乱序；金额不一致必须转人工而不是重试。
- 验证：重放同一回调幂等；篡改金额返回失败并落人工；支付超时后商品回到在售。

### Phase 4：订单/交易状态机对齐

- 操作：新增状态映射表（MagicSenior 0/1/7/2 ↔ 现有 Order/Trade 状态）；确认收货事务内完成「订单完成 + 商品已售 + 建结算单」，事务外发起转账；失败不回滚；新增/校准自动确认任务与 15 分钟支付超时任务。
- 风险：存量数据码值语义错位；定时任务重复执行。
- 验证：下单→支付→卖家交付→买家确认全链路；弱网重复确认只产生一张结算单；超时任务不误伤已支付单。

### Phase 5：授权域 + 结算接入

- 操作：
  - `TransferAuthService`：init（0/1/2 状态机、先 reset 再发起）、notify（`TAKING_EFFECT/CANCELLED/FAIL`）、status、reset；
  - `SettlementService.transfer()`：读钱包 `authorization_id`，有值走免确认，无值走需确认；`applyState` 映射不变；失败分流新增授权失效码（回落到需确认或转人工）；
  - `ct_settlement.transfer_mode` 记录本次实际模式，便于对账。
- 风险：授权回调先于本地落库到达（需返回失败让微信重推）；授权失效后免确认转账报错，需要自动降级重发。
- 验证：未授权→发起转账得 `WAIT_USER_CONFIRM`；完成授权→同一笔结算改走免确认并 `SUCCESS`；回调重放不重复发消息。

### Phase 6：小程序端

- 操作：
  - 新增 `utils/transfer-auth.js`（查询状态→reset→init→`wx.requestMerchantTransfer`→轮询）；
  - `pages/publish/index.js`：**发布前强门槛**（未授权先拉起授权，失败则阻断发布并提示）；
  - `pages/my-income/index.js`：展示授权状态并提供「去授权」入口；
  - `utils/config.js`：新增 `MCH_ID`、`APPID` 常量；
  - 保持现有 `order-confirm` → `wx.requestPayment` 与 `pay-result` 轮询逻辑。
- 风险：`wx.requestMerchantTransfer` 基础库版本要求；用户取消授权后的状态回写。
- 验证：真机走完发布前授权；取消授权后可重试；已授权用户发布不被阻断。

### Phase 7：联调、灰度与文档收尾

- 操作：开启 `cm.pay.enabled=true`，先用 0.10~1 元小额订单串完整链路；灰度名单验证；最后把 `Task.md` 状态改 ✅ 并回写实现细节。
- 风险：真实资金操作不可逆；灰度期间回调地址变更需同步商户平台。
- 验证：见第 8 节。

---

## 8. 验证方案

1. **静态校验**：`mvn -q -pl server/cm-app -am test`（或 `mvn -q -DskipTests package` 至少保证编译）；小程序改动用 `node --check` 逐个校验。
2. **契约校验**：新增接口返回结构与附录 A 一致；回调成功返回裸 `{"code":"SUCCESS","message":"成功"}`。
3. **数据库校验**：Flyway 连续执行两次无重复；`ct_user_wallet` 单用户单行；`ct_settlement` 能读出 `transfer_mode`。
4. **真实商户小额冒烟**（必须）：
   - 未授权卖家发布 → 被拦截并完成授权；
   - 买家支付 0.10 元 → 回调成功 → 订单已支付；
   - 卖家交付、买家确认 → 结算单生成 → 免确认转账 → `state=SUCCESS` → 收入页到账；
   - 强制关掉授权（新用户）→ 走需确认模式 → 确认收款后到账；
   - 超时未支付 → 关单 → 商品回到在售；
   - 退款链路 → 退款回调 → 订单/退款状态正确。
5. **回归**：首页列表、商品详情、消息中心、我的订单、我的收入、CSV/管理后台结算查询。

---

## 9. 风险清单与回滚

| 风险 | 影响 | 缓解 | 回滚 |
| :--- | :--- | :--- | :--- |
| 1005 场景未开通/报备字段不符 | 授权与转账全部失败 | Phase 0 先人工确认；未配置时转人工并告警 | 关闭 `WX_TRANSFER_SCENE_ID`，结算回人工 |
| 授权回调地址不可达 | 授权永远停在「授权中」 | 上线前外网验证；提供主动查询兜底 | 前端 `reset` + 重新发起 |
| 免确认转账接口报错 | 钱转不出去 | 保留需确认兜底；错误码分流；24h 换号重发 | `cm.pay.transfer-auth-enabled=false` 回退需确认模式 |
| 回调重复/乱序 | 重复到账通知/状态错乱 | 全部 CAS + 终态短路 | 无需回滚，幂等可重放 |
| 状态机重构导致存量单错位 | 订单显示异常 | 只做等价映射、不改库内码值；灰度 | 回退代码版本，库表新增列不影响旧代码 |
| 证书/密钥误提交 | 安全事故 | 文档脱敏、`.gitignore` 校验、日志脱敏 | 立即轮换密钥/证书 |

---

## 10. 已确认决策与遗留待定

已确认：

- **D1 范围**：整套支付链路重构（支付、退款、结算、订单状态机、超时任务、前端支付/授权）。
- **D2 触发点**：发布闲置前强门槛（未授权不可发布）。
- **D3 场景**：沿用 `1005 佣金报酬`，两组报备字段。
- **D4 兜底**：保留「需收款人确认」模式作为降级。

遗留待定（实施前需确认）：

- **D5** 存量卖家 `authorization_id` 是否需要回填：建议**不回填**，首次授权时惰性创建钱包（成本最低）。
- **D6** 小程序 `mchId/appId` 下发方式：常量写死 vs 后端配置接口。建议常量（与 MagicSenior 一致，少一次请求）。
- **D7** 是否保留 `ct_payment` 现表结构：建议保留，仅补 `mch_id/appid` 审计字段（可选）。
- **D8** 管理后台是否需要「结算人工处理/授权状态」页面：本次若不要求，先不做。

---

## 11. 执行前文档同步清单

1. `Task.md`：新增「微信商家支付全链路重构（MagicSenior 迁移）」任务行，状态 ⏳，涉及文档列全。
2. `document/api/06_接口设计说明书_campus-market_v1.0.md`：追加附录 A 四个接口与错误码（建议新增 `3401 TRANSFER_AUTH_FAILED`、`3402 TRANSFER_AUTH_REQUIRED`）。
3. `document/database/…`：追加 `ct_user_wallet` DDL 与 `ct_settlement` 新字段说明。
4. `document/design/payment-migration-plan_2026-10-27.md`：本方案落盘（确认后创建）。
5. 若项目存在 `Frontend.md`/`Backend.md`：分别补充授权 UI 流程与授权/结算后端逻辑。

---

## 附录 A：API 契约草案

> 统一前缀 `/api`，鉴权沿用现有 Bearer；回调接口 `@PublicApi`。

### A1 `POST /transfer-auth/init`

- 功能：发起免确认收款授权，返回拉起微信授权页的 `package`。
- 入参：`{}`（用户取 token 中的 uid）
- 出参：

```json
{
  "code": 0,
  "data": {
    "outAuthorizationNo": "AUTH20261027153000xxxx",
    "packageInfo": "affff...",
    "status": 1
  }
}
```

- 行为：已授权（2）直接返回 `status=2` 且 `packageInfo=null`；授权中（1）先 reset 再发起；无 openid 返回 `3401`。

### A2 `GET /transfer-auth/status`

- 出参：`{ "status": 0|1|2, "authorized": false, "authorizationId": null }`
- 行为：`status=1` 时主动查询微信并刷新本地状态。

### A3 `POST /transfer-auth/reset`

- 功能：把卡在「授权中」的本地状态重置为 0，用于重新发起。
- 出参：`{ "status": 0 }`

### A4 `POST /payment/transfer-auth/notify`（`@PublicApi`）

- 功能：微信授权结果回调（验签 → 解密 → 按 `out_authorization_no` 更新钱包）。
- 响应：`{"code":"SUCCESS","message":"成功"}`；本地未找到记录返回 500 让微信重推。
- 状态映射：`TAKING_EFFECT → 2`；`CANCELLED / FAIL → 0`。

### A5 错误码新增建议

| 码 | 含义 | 前端处理 |
| :--- | :--- | :--- |
| 3401 | 授权发起失败（无 openid/微信报错） | 提示重试或重新进入小程序 |
| 3402 | 未完成转账授权，不可发布/结算 | 拉起 `wx.requestMerchantTransfer` |
| 3403 | 授权查询失败 | 提示稍后重试 |

---

## 附录 B：数据库 DDL 草案（V8）

```sql
-- 卖家收款钱包（免确认收款授权状态）
CREATE TABLE ct_user_wallet (
  id                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id              BIGINT       NOT NULL COMMENT '用户ID',
  openid               VARCHAR(64)  NOT NULL COMMENT '微信openid',
  transfer_auth_status CHAR(1)      NOT NULL DEFAULT '0' COMMENT '0未授权 1授权中 2已授权',
  out_authorization_no VARCHAR(64)  NULL COMMENT '授权单号（申请时生成）',
  authorization_id     VARCHAR(64)  NULL COMMENT '微信授权ID（成功后回写）',
  auth_time            DATETIME     NULL COMMENT '授权生效时间',
  last_transfer_no     VARCHAR(64)  NULL COMMENT '最近一次转账单号',
  last_transfer_time   DATETIME     NULL COMMENT '最近一次转账时间',
  fail_reason          VARCHAR(300) NULL COMMENT '失败原因',
  create_time          DATETIME     NOT NULL COMMENT '创建时间',
  update_time          DATETIME     NOT NULL COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user (user_id),
  UNIQUE KEY uk_out_auth_no (out_authorization_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户收款钱包/转账授权';

-- 结算单补充转账模式审计
ALTER TABLE ct_settlement
  ADD COLUMN transfer_mode  VARCHAR(16) NULL COMMENT 'AUTH免确认/CONFIRM需确认' AFTER status,
  ADD COLUMN authorization_id VARCHAR(64) NULL COMMENT '本次转账使用的授权ID' AFTER transfer_mode;
```

> 说明：`out_authorization_no` 唯一键允许多个 NULL（MySQL 语义），未发起授权时为空。

---

## 附录 C：迁移映射速查（MagicSenior → campus-market）

| MagicSenior | campus-market 目标 |
| :--- | :--- |
| `ms_payment_order` | `ct_payment` |
| `ms_refund_order` | `ct_refund` |
| `ms_settlement_order` + `ms_transfer_bill` | `ct_settlement` |
| `ms_user_wallet` | `ct_user_wallet`（新增） |
| `campus.wechat.pay.*` | `cm.pay.*` + `WX_*` |
| `@Anonymous` | `@PublicApi` |
| `WechatPayV3Client` | `WxPayGateway`（SDK + 通用 HTTP） |
| `/campus/payment/jsapi/create` | `POST /orders` 内联 `payParams`（现状保留） |
| `/campus/notify/payment|refund|transfer|transferAuth` | `/payment/notify`、`/payment/refund/notify`、`/settlement/notify`、`/payment/transfer-auth/notify` |
| `uni.requestPayment` / `wx.requestMerchantTransfer` | 原生 `wx.requestPayment` / `wx.requestMerchantTransfer` |

---

**请确认本方案（尤其第 10 节遗留待定 D5~D8）。确认后我将先落盘本方案到 `document/design/payment-migration-plan_2026-10-27.md`，再按 Phase 0→7 依次更新文档并实施代码。**
