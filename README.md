# campus-market（校园集市）

面向高校的**同校**二手商品交易微信小程序：选择学校 → 浏览/搜索本校闲置 → 微信支付下单 → 线下当面交付 → 确认收货 → 平台扣服务费后转账结算给卖家。

在此闭环之上增加四条增长线：**求购广场**（反向需求）、**精准提醒**（上新/降价/求购命中）、**分享得曝光**、**AI 发布助手**。

## 当前进度

| 阶段          | 交付物                                                                                                                                       | 状态            |
| ----------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ------------- |
| **1 产品与需求** | `document/PRD/` 下 00 产品方案（v1.1）、01 需求规格（v1.1）、02 留存提案                                                                                     | ✅ 已完成，**待确认** |
| 2 UI 设计     | 方向 A 锁定；25 个页面文件（含 P04b/P07b）+ 状态规范出稿；契约 v1.1 `document/design/design-contract.md`；**复审记录 `document/design/ui-review-v1.md`（24 项，P0 全修）** | ✅ 已完成，待验收     |
| 3 系统架构      | `document/architecture/03_系统架构设计说明书_campus-market_v1.0.md`（v1.1，JDK 17）+ `adr/ADR-001~008`；**服务器独占改造记录 `04_服务器接管与清理记录_v1.0.md`**                      | ✅ 已完成        |
| 4 数据库设计     | `document/database/05_数据库设计说明书_campus-market_v1.0.md`；`sql/schema.sql`（23 表，已执行）、`sql/data.sql`（已执行）、`sql/migrate/20261025_v1.1_*.sql`（增量，已执行）、`sql/verify_constraint.sql`、`sql/verify_index.sh` | ✅ 已完成，**已落库并验证** |
| 5 页面与接口     | `document/api/06_接口设计说明书_campus-market_v1.0.md`（115 个操作、错误码表、24 页映射、6 条时序）；`document/api/openapi.yaml`（OpenAPI 3.0.3）；`document/api/verify_api.py`（契约自检） | ✅ 已完成，**9 项决策已定稿** |
| 6 编码与测试     | **全量完成**：后端 107 接口（112 项单测、累计 200+ 项真库冒烟）+ 管理端前端（24 项冒烟）+ 小程序 23 页（结构自检五项校验 0 错误，曾抓出 4 处 navigateTo 去 tab 页真机 fail）。**部署落地**：compose 三容器 + nginx 端到端打通，公网 HTTPS 已可访问管理端与 API。**测试报告** `document/test/07_测试报告_campus-market_v1.0.md`、**上线提审清单** `document/ops/08_上线与提审清单_v1.0.md` 已出稿 | ✅ 代码侧收官，**提审前待办**：类目资质 B7、模板 ID T1、真机全链路 T3（见 ops 清单） |

## 技术栈

| 层    | 选型                                                                                                            |
| ---- | ------------------------------------------------------------------------------------------------------------- |
| 小程序  | 微信原生框架（WXML/WXSS/JS），无第三方 UI 库                                                                                |
| 后端   | **Java 17** + Spring Boot 3.5.16 + MyBatis 3.0.4 + HikariCP + MySQL 8 + Redis（见 `adr/ADR-007`） |
| 管理端  | Vue 3 + Vite + Element Plus + Pinia + Vue Router 4                                                            |
| 支付   | 微信支付 V3 JSAPI + 商家转账到零钱 + 退款                                                                                  |
| 部署   | 阿里云 ECS（101.37.78.97，**独占**）+ Docker Compose（`mk-mysql` / `mk-redis` / `mk-backend`）+ **宿主 nginx**（`/mk/` 前缀） |
| 部署目录 | `/opt/campus-market/`：compose、`.env`(600)、`certs/`、`data/{mysql,redis}`、`jar/`、`nginx/html/`、`logs/`、`sql/`   |

> **工具链已实测（2026-10-25，不是推断）**：`mvn package` 通过（无依赖冲突）→ 启动 **1.97 s** → Tomcat 10.1.55 → `jakarta.validation` 生效（非法入参返回 400）→ records / sealed / 文本块 / `instanceof` 模式匹配全部可用。
> 两个坑：① **`switch` 模式匹配在 JDK 17 仍是预览特性，编译直接报错**，别照抄 JDK 21 的示例；② `/actuator/health` 在 DB/Redis 不通时是 **DOWN**，容器健康检查必须用 `/actuator/health/liveness`。详见 `adr/ADR-007`。

## 目录规划（随阶段逐步落地）

```
campus-market/
├── design/                  # 可运行设计稿（HTML，浏览器直接打开）
├── document/
│   ├── PRD/                 # 产品方案 + 需求规格（已完成）
│   ├── design/              # 设计契约与规范（阶段 2）
│   ├── architecture/        # 架构设计 + ADR（阶段 3）
│   ├── database/            # ER 与表设计（阶段 4）
│   ├── api/                 # 页面与接口设计（阶段 5）
│   └── test/                # 测试用例与报告（阶段 7）
├── server/                  # 后端（阶段 6，8/8 档全部完成：鉴权 + 登录 + 商品域 + 交易域 + 结算/退款域 + 求购 + 消息/订阅 + AI + 管理端）
│   ├── pom.xml              #   cm-parent：统一版本与依赖管理
│   ├── cm-common/           #   共享内核：Result / ErrorCode / 费用计算 / 业务编号（无 Web 依赖）
│   └── cm-app/              #   运行体：module/{system,market,trade,wanted,message,subscription,ai,admin} + support/{image,crypto,content,ratelimit} + 配置 + Flyway 迁移
├── admin/                   # Vue3 管理端（阶段 6 已建：Vite + Element Plus + ECharts，12 路由，base=/mk/admin/）
├── miniprogram/             # 微信原生小程序（阶段 6 已建：22 页 + tabBar + 设计契约 token + request/fmt/order-route util）
├── deploy/                  # 部署编排（docker-compose 三容器 + nginx conf，2026-10-26 已实装并端到端验证）
└── sql/                     # 表结构唯一真相 + 初始化 + 增量迁移（阶段 4/6）
```

## 核心规则速记

- **学校隔离**：商品归属发布时学校，不可迁移；下单必须同校。
- **资金**：买家实付 = 标价；服务费 = min(max(标价×费率, 最低服务费), 标价−0.01)；卖家实收 = 标价 − 服务费（下单锁价）。
- **最低售价**：需满足「结算额 ≥ 0.10 元」，默认参数下为 0.60 元。
- **履约**：支付 → 卖家上传凭证 → 买家确认 / 72h 自动确认 → 结算。
- **兜底**：未交付可退款；已交付争议走仲裁；一切资金操作幂等。
- **退款**：独立成域（`ct_refund` 六态），与订单状态分离；卖家同意 → 调微信退款 → 失败降级转仲裁，到账只认微信回调 `SUCCESS`；48h 未处理超时自动同意；服务费全额退。
- **求购**：15 天有效、每人同时 ≤5 条、不产生订单与资金，撮合后仍走正常商品下单；免鉴权可逛，联系方式频控 10 次/日（留痕 + 计数）。
- **提醒**：只推用户显式订阅的内容；订阅消息每日 ≤3 条、22:00-08:00 免打扰、总开关可关。
- **订阅**：关键词/分类各 ≤10（`mk.subscribe.max.*`）；重复订阅幂等返回既有行，靠唯一索引 `uk_user_type_target`（分类）+ `uk_user_type_keyword`（关键词）+ 捕 1062；收藏降价订阅由收藏行为隐式创建，不经订阅 API。
- **消息**：三类（交易/系统/提醒）；`targetPath` 由服务端按 `bizType`+`bizId` 反查拼（失效目标返回 null，前端只展示不跳转）；交易类通知不受提醒总开关约束。
- **分享加权**：分享后 24h 内首页「最新」加分，同商品每日 1 次、同人每日 3 次，不承诺位置。
- **AI 发布助手**：只做建议不自动发布；超时 8s 或失败回退规则模板，不阻断发布。
- **DB 层三条硬约束**（已实测生效）：金额必须满足 `total = fee + settle`；一个商品只能有一个有效订单（生成列 + 唯一键）；一个订单只能有一笔处理中退款。下单靠 `1062` 判并发，不用先查后插。

## 数据库（阶段 4 已落地）

| 项 | 值 |
| --- | --- |
| 库 / 账号 | `campus_market` / `mk`（仅本 schema 权限，无建库权） |
| 表 | **23 张**，InnoDB，`utf8mb4_0900_ai_ci` |
| 索引 | **84 个索引对象**（23 表 × 主键 23 + 二级 61）。⚠️ 统计口径必须是 `COUNT(DISTINCT CONCAT(table_name, index_name))`——只按 `index_name` 去重会得到 56，因为 `uk_order`、`idx_seller_status_time` 这类同名索引跨表被合并了 |
| CHECK 约束 | **7 个**（金额恒等、售价>0、预算不倒挂、结算额恒等） |
| 初始化 | 22 所学校 / 10 个分类 / **42 项参数** / 4 个角色 / 1 个管理员 |
| 管理员初始账号 | `admin` / `Mk@Admin2026`（BCrypt，**首次登录必须改密**；部署当天第一件事就是改它） |
| 迁移 | **Flyway**：`V1__baseline.sql` 由 `sql/gen_flyway_baseline.py` 从 `schema.sql` + `data.sql` 生成，勿手改 |
| 验证 | `bash sql/verify_index.sh`（自动建临时库造数 → 12 条 EXPLAIN → 删库）、`mysql --force --unbuffered < sql/verify_constraint.sql` |

## 后端（阶段 6 第 1–8 天，已实测）

```
mvn -q clean package          → BUILD SUCCESS，112 项单测全绿（cm-common 27 + cm-app 85），campus-market.jar 54 MB
java -jar campus-market.jar   → 启动 9.2 s（含 Flyway 校验/迁移 + Redis 建连），参数自检「共 42 个键」
```

| 已验证 | 证据 |
| --- | --- |
| 空库 → Flyway 全量建表 | 临时库 `mk_flyway_test`：24 表（23 业务 + `mk_schema_history`）、42 参数、22 学校，`version=1` 记为 applied |
| 已有库 → 只写基线不重复建表 | **生产库** `campus_market`：`Successfully baselined schema with version: 1` + `Schema is up to date. No migration necessary.`，零 `Duplicate table` |
| 后续增量自动执行 | 临时加 `V2__smoke_demo.sql` → `Migrating to version "2"` → 表创建成功（验证后已删除） |
| 契约一致性 | `/api/configs/public` 返回**恰好 10 个字段**，与 `openapi.yaml#PublicConfig` 完全一致 |
| 统一响应体 | 404 → `{"code":1004,...,"traceId":"..."}`；响应头含 `X-Trace-Id`；**无多余字段** |
| 健康检查分工 | `/api/health` 探业务（DB 可读 + 回显费率 `"0.02"/"0.50"/"0.60"`，**免鉴权**）；`/actuator/health/liveness` 只探进程 |
| 鉴权链路 | 无 token / 假 token / 已登出 token → HTTP 401 + `code=1002`；公共接口带坏 token 仍 200 |
| 登录 + 学校 + 分类 | **22 项冒烟全过**（连生产库、真调微信接口）：学校 22 所字母分组有序、`kw=浙` 命中、分类未登录 `onSaleCount` 为数字 0、未同意协议 `1107`、无效 code `1101` |
| **商品域 13 个接口** | **101 项冒烟全过**（连生产库）：1200×900 PNG → 1080×810 + 360 缩略图落盘、游标翻页无重复、`PRICE_ASC/DESC` 有序、`%` 转义、6 类发布校验、联系方式 AES 解密、收藏幂等、分享「同商品仅 1 次」、CAS 上下架、逻辑删除后详情 2001 |
| **交易域 9 个接口** | **90 项冒烟全过**（连生产库 + **真实调微信支付**）：下单锁价 `45.00 = 0.90 + 44.10`、并发抢单 `[0, 3004]`、重复下单幂等返回同一单、买家侧 `settleAmount` 恒为 null、卖家侧可见实收、超时惰性关闭且商品回在售、伪造回调验签被拒 |
| 微信支付凭证 | 预支付返回 `400 PARAM_ERROR 无效的openid`、查单返回 `404 ORDER_NOT_EXIST` —— **都是签名通过后的业务错**（失败会是 `401 SIGN_ERROR`），证明商户三件套、`PUB_KEY_ID` 公钥模式、`appid` 绑定全部有效 |
| 增量迁移 | `V2__order_no_comment.sql` 在**生产库**执行成功：`Migrating to version "2"` → `mk_schema_history` 两条记录（baseline 1 + SQL 2，`success=1`） |
| **凭证/确认/结算 7 个接口** | **24 项冒烟全过**（连生产库）：O07 未支付 `3008`、买卖双方视角返回对方完整号码、留痕写 `ct_contact_view`、非参与方 `3006`；O09 卖家上传凭证 `1→2`、买家/非参与方/空凭证分别 `1003`/`3006`/`3007`、重复上传幂等、凭证落 `ct_order_proof`；O10 卖家确认 `1003`、买家未勾选 `1001`、正常确认 `FINISHED` + 结算转人工（转账场景未配置）、订单 `2→3` 商品 `2→3`、重复确认幂等；ST01/ST02/ST03 收入列表/汇总/主动同步全对 |
| V3 迁移 | `V3__contact_view.sql` 在**生产库**执行成功：`Migrating to version "3"` → `mk_schema_history` 三条记录，`ct_contact_view` 已建 |
| **退款/求购 15 个接口** | **24 项冒烟全过**（连生产库 + 真调微信退款）：R01 申请退款可退状态校验 + 并发双闸、R02 详情、R03 同意退款 → 微信退款失败优雅降级转仲裁、R04 拒绝转仲裁、R05 撤回回待交付/待确认；PY02 退款回调伪造签名被拒；W01 求购发布（预算/联系方式/单用户 5 条上限/15 天有效期）、W02 广场游标翻页、W03 详情 `isMine` 判断、W04 联系方式频控 10 次/日 + 留痕、W05 解决、W06 关闭、W07 重发、W08 我的、W09 本周新求购角标 |
| V4 迁移 | `V4__subscription_keyword_uk.sql` 在**生产库**执行成功：`Migrating to version "4"` → `ct_subscription` 新增 `uk_user_type_keyword` 唯一索引（关键词订阅幂等，与分类订阅的 `uk_user_type_target` 互补） |
| **消息/订阅/提醒 10 个接口** | **36 项冒烟全过**（连生产库）：M01 列表游标分页 + type 过滤 + 字段齐全、M02 未读数 total + byType 分组、M03 单条已读返回 `unreadTotal` + 不存在 5001、M04 全部已读、M05 订阅列表 settings/keywords/categories/limits、M06 关键词/分类订阅 + 重复幂等返回既有行 + 上限校验 + 参数校验、M07 删除 + 重复删除 5003、M08 提醒设置读写（落库 `ct_user.alert_enabled`）、M09 额度上报累加（大小写不敏感）+ 非法模板键拒；**targetPath 反查**：真实商品拼 `/pages/product/detail?id=X`、失效商品/订单返回 null |
| **AI + 管理端 44 个接口** | **31 项冒烟全过**（连生产库 + **真调火山 AI**）：AD01 登录（正确/错误密码 9001、不存在用户同码不泄露、连错 5 次锁 15 分钟）、AD03 我的信息 + 菜单；**双向越权拦截**（用户 token 打管理 401 / admin token 打用户 401）；AD32 参数列表 42 条 + AD33 改值读回、不存在键 9004、**费率超 [0,1] 拒绝**（按键名校验）；AD04/AD08 学校/分类列表含关联计数；AD12/18/22/26/29 五大业务列表空库 200；AD34/35 看板四组指标 + 趋势折线；AD28 对账；AD36 日志留痕可查；AD40 角色 4 个；**AI01 三连发 `source=AI`（6.6s/8.1s/9.0s，glm-5.3-flash 真实生成标题/描述）**、AI03 额度 20/日 |
| **管理端前端（admin/）** | **24 项冒烟全过**（连生产后端）：Vite build 13.9s → dist 2.6MB → 传服务器 `/opt/campus-market/nginx/html/`；index.html 引用 `/mk/admin/assets/` 正确前缀；登录→AD03 菜单（12 项含超管专属）→13 个页面首屏接口全 200；配置改值+回滚链路（费率超界 1001 拒、原值不丢）；用户 token 打管理接口 401。12 个路由页面：登录/工作台（ECharts 趋势）/学校/分类/商品审核/订单（CSV 导出）/退款仲裁/结算+对账/求购/参数/日志（前后值展开）/管理员/角色权限 |
| 单测覆盖 | **112 项全绿**（`cm-common` 27 + `cm-app` 85）：资金 15 + 元分转换 5 + 单号 7 + 游标 8 + JWT 8 + 订单状态机 14 + 订单规则 2 + 商品枚举 7 + 加解密 8 + 机审绕过 8 + 图片处理 8 + 结算状态映射 4 + 退款规则 4 + 求购枚举 3 + 消息枚举 2 + 订阅枚举 3 + 管理端权限模型 5 + AI 规则 1 |

> 十八个坑记录在案（绝大部分在真库冒烟时才发现，编译与单测全绿）：
> ① `Result.isSuccess()` 会被 Jackson 当属性序列化出去，必须 `@JsonIgnore`；
> ② 全局 `Long → String` **连 `Long.TYPE` 也转了**，计数字段必须用 `int`——`SearchResult.total` 曾返回 `"3"`；
> ③ 鉴权默认拦截一切，免鉴权必须显式标 `@PublicApi`——漏标时连 `/health`、`/configs/public` 都 401；
> ④ `BigDecimal` 默认输出成 JSON number（`89.0`），金额必须全局序列化成 `"89.00"` 字符串；
> ⑤ `selectHeader` 少查 `price` 列 → 上架时被当成「没填售价」拒掉，**只有点一次「上架」才会暴露**；同一次还漏了 `delivery_type`/`meet_place`，导致确认订单页交付方式恒为「面交」、约见地点恒空；
> ⑥ `pkill -f "server.port=18xxx"` 写在 ssh 行内命令里会匹配到承载它的 `bash -c` 并自杀（exit 255 无输出），必须走 `bash -s < 脚本`；
> ⑦ 生产库已建立 `mk_schema_history`（baseline version=1, success=1），这本是部署当天必做的一步，验证时提前做掉了；
> ⑧ **订单号用随机数在同秒批量生成时会碰撞**——6 位随机、同秒 1 万次，单测直接抓到约 50 次重复（生日问题），已改为进程内自增序号；
> ⑨ 用 `mysql` 客户端往库里插中文必须带 `--default-character-set=utf8mb4`，否则按 latin1 落库，「冒烟卖家」变成 `å†’çƒŸå®¶`（表现为接口返回乱码，但 Java 常量字符串正常，容易误判成序列化问题）；
> ⑩ 裸跑 jar 连不到容器名 `mk-mysql`（不在 docker 网络里），要覆盖 `MK_DB_HOST=127.0.0.1 MK_DB_PORT=3306`；
> ⑪ 订单号末 6 位从「3 位随机」改成「6 位序号」后，V1 基线里的列注释已过时；**V1 被 baseline 后 checksum 锁死不能改**，只能加 `V2` 迁移改注释。
> ⑫ **商家转账必须先在商户平台申请「商家转账」场景**，`transfer_scene_id` 是接口必填、场景 ID 只有申请通过后商户后台才显示；未配置时 `transferEnabled()` 返回 false，结算走 `markManual` 转人工——这是**刻意的优雅降级**，不是 bug，但上线前必须把场景 ID 配进 `.env`，否则第一笔确认收货就「钱转不出去」。
> ⑬ **裸跑 jar 时 `mk-redis` 容器没有把端口映射到宿主机**（MySQL 映射了 `127.0.0.1:3306`，Redis 没有），`MK_REDIS_HOST=127.0.0.1` 连不上；要 `docker inspect mk-redis` 查容器 IP（本例 `172.20.0.3`），启动脚本覆盖 `MK_REDIS_HOST=172.20.0.3`。档 5 冒烟没暴露是因为那几个接口不依赖 Redis 限流，档 6 求购联系方式频控（`RateLimiter`）才触发。
> ⑭ **glm-5.3-flash 默认带思考且不能关**（`thinking.type=disabled` 返回 400 `InvalidParameter`），思考 token 计入 `max_tokens`：500 全被思考吃掉 → content 空/超时；实测思考约 600-1300 字符，`max_tokens` 须给 2000、ECS 出网单次 6.6~9.3s，**8s 超时必炸**，默认 15s（`AI_TIMEOUT_MS` 可配）。doubao 系按前缀加 thinking disabled 的经验**不适用于 glm**。
> ⑮ **AD33 费率边界校验曾写错对象**：`value.contains("fee.rate")` 检查的是「配置值」而不是「键名」——费率改成 5 直接写进生产库（冒烟当场污染 `mk.fee.rate`，已恢复 0.02）。教训：**校验参数名与被校验对象要逐字核对**；冒烟碰配置后必须逐键回读断言。
> ⑯ **`POST /admin/login` 漏标 `@PublicApi` 第三次踩同一个坑**（前两次：`/health`、`/configs/public`）——fail-closed 拦截器下，任何「登录前可达」的接口都必须显式标记，新增接口先想这一件事。
> ⑰ **前端字段名必须以冒烟实测为准，不能凭记忆猜**：AD32 配置接口返回 `key/value`，前端初版写成了 `configKey/configValue`（数据库列名），24 项冒烟里当场 KeyError 暴露后修正。管理端 Service 大量返回 `Map<String,Object>`，**每写一个页面先 curl 一遍真实响应再定字段名**。
> ⑱ **RestTemplate/RestClient 调微信时必须兜 text/plain 响应**：`code2session` 在 appid 非法/服务器 IP 不在白名单时，微信返回 `Content-Type: text/plain` 的 JSON 体——按声明类型反序列化直接抛 `HttpMessageConverter` 异常，日志里只看到「no suitable HttpMessageConverter」根本不知道是 code 错。修复：`.exchange()` 按 String 收 + 手动 ObjectMapper 反序列化，非 JSON 落日志。**小程序登录链路冒烟（假 code → 1101）意外抓出此 bug**。

## 待用户确认

**A. 需要你去后台操作（我做不了，不阻塞编码，但阻塞上线）**

1. 微信小程序后台：**类目**改「教育 / 二手」并提交资质；**服务器域名白名单**加 `https://hyfastservice.com`；旧版本下线。
2. 微信**订阅消息模板**：申请 3 个（降价提醒 / 求购命中 / 订单待确认），拿到模板 ID 后填配置——没有模板 ID 时提醒功能只能用站内消息。
3. 阿里云控制台：**公网带宽**（元数据只给了内网 1 Gbps，图片是最大带宽消耗）。
4. ✅ **微信 AppSecret 与支付凭证已配好**（2026-10-25 从旧项目备份中提取并实测验活）：`/opt/campus-market/.env` 29 键 + `certs/` 三件套；`stable_token` 换 token 成功、商户证书签名通过、火山 AI key 200。**商户已启用「微信支付公钥」模式**，回调验签须用 `pub_key.pem` + `PUB_KEY_ID`。
5. **联系方式加密密钥 `MK_CONTACT_KEY`（建议部署前显式配）**：商品联系方式以 AES-256-GCM 存 `ct_product.contact_phone_cipher`。未配置时从 `MK_JWT_SECRET` 派生（本地开发不用多备一个变量），但**更换 JWT 密钥会导致历史联系方式全部解不开**。生产配法：`openssl rand -base64 32` → 写进 `.env` 的 `MK_CONTACT_KEY`。这一项不阻塞开发，只影响「以后能不能换 JWT 密钥」。
6. **商家转账场景 ID `WX_TRANSFER_SCENE_ID`（上线前必须申请并配置）**：确认收货后要把货款转给卖家，必须先在「微信商户平台 → 产品中心 → 商家转账」申请开通，通过后商户后台会显示可用场景值（如现金营销/佣金报酬等）。申请下来后把 `WX_TRANSFER_SCENE_ID`（及对应 `WX_TRANSFER_SCENE_INFO_TYPE`/`WX_TRANSFER_SCENE_INFO_CONTENT` 报备信息）填进 `/opt/campus-market/.env`。**未配置时结算会直接转人工**（不会静默丢钱，但卖家拿不到自动转账）。

**B. 已按默认值落地，随时可改（不阻塞）**

5. 详情页「购入价」：默认展示，且仅当高于售价时显示。
6. 求购联系方式：开放，10 次/日（`mk.wanted.contact.daily.limit`）。
7. 服务费率 / 最低服务费 / 支付超时 / 自动确认：2% / ¥0.50 / 30 min / 72 h。
8. 卖家提醒：即时成单 + 每日 21:00 汇总一次。

**C. 已执行的破坏性动作**

9. ✅ **旧项目备份已删除**（2026-10-25，你确认「直接删」）：服务器 `/opt/backup/pre-cleanup-20261025/`（78 MB）、`magicsenior-full-backup-*.tar.gz`（1.8 G）、`magic_senior-db-*.sql.gz`（64 K）全部删除，磁盘 15 G → 13 G。删除前已把微信/支付/AI 凭证提取验活并落到 `/opt/campus-market/.env`。
   ⚠️ 唯一残留副本：本地 `backup/20261025-server-cleanup/` 的两个库 dump（88 K + 65 K）。`/opt/backup/migrate-20261025/` 是**新项目**迁移前快照，不要当旧备份删。

**已决策（不再是待确认项）**

- ✅ **AI 供应商 = 火山引擎 Coding Plan**（2026-10-25 定）：端点必须 `.../api/coding/v3`，模型 `glm-5.3-flash`；doubao 系按模型名前缀加 thinking disabled，glm 加了会 400。
- ✅ **数据库迁移 = Flyway**（2026-10-25 定）：`V1__baseline.sql` 由 `sql/schema.sql` + `sql/data.sql` 生成；生产已有库走 baseline 跳过 V1。见 `adr/ADR-008`。
- ✅ **管理员初始密码**：编码期保留 `Mk@Admin2026`，**部署当天第一件事改掉**，已写进部署清单。
- ✅ 服务器独占：`magic-senior` 与 `campus-trade` 已连程序带数据清理，详见 `document/architecture/04_服务器接管与清理记录_v1.0.md`。
- ✅ 复用 AppID `wx58e0b2c3308470af` + 商户号 `1707684859`（旧项目清除后不再冲突）。
- ✅ 数据源：`campus_market` 独立 schema + 专用账号 `mk`。
- ✅ 网关：**宿主 nginx**（原计划容器，因宿主已装且 certbot 原生集成而修正）。
- ✅ 部署形态：`hyfastservice.com/mk/` 路径前缀（子域待 DNS 就绪）。
- ✅ **运行时改为 JDK 17**（2026-10-25 用户决定）：Spring Boot **3.5.16** + MyBatis **3.0.4** + HikariCP，镜像 `eclipse-temurin:17-jre-jammy`。**不升 Spring Boot 4.x**——`mybatis-spring-boot-starter` 最新发布版 3.0.4 只声明支持 Boot 3.2–3.5，4.x 适配仅存在于 master 分支；`druid-spring-boot-4-starter` 在 Maven Central 不存在。完整论证 + 实测数据见 `document/architecture/adr/ADR-007-运行时JDK17与SpringBoot3.5.md`。

**接口阶段决策（v1.1 已定稿，详见 `document/api/06_接口设计说明书` §7）**

1. 买家侧服务费展示**后台可配**：`mk.fee.buyer.visible`，当前 `0`（隐藏）。开启后买家只看到「平台服务费 ¥X（由卖家承担）」，`settle_amount` 永不返回。
2. 退款时服务费**全额退**（平台不收，与订单金额等额退回）。
3. 商品联系方式查看限额 **20 次/日**，配置化 `mk.product.contact.daily.limit`（求购 10 次/日）。
4. 提醒总开关与协议同意**已落库** `ct_user`（`alert_enabled` / `agreement_version` / `agreement_time`），不再用 Redis。
5. 手机号 `MK_PHONE_PEPPER` **不轮换**（更换会导致存量号码全部无法匹配）。
6. 卖家提醒频率：即时成单 + 每日 21:00 汇总一次。
7. 学籍核验不做；号码隐私（虚拟号）不做。
8. 管理端前端路径 `/mk/admin/`（后端接口仍为 `/mk/api/admin/**`）。

> **UI 复审 6 项全部落地**：号码隐私（不做）、学籍核验（不做）、服务费展示（后台可配）、提醒频率（即时+日汇总）、求购联系方式（开放 10 次/日）、详情页购入价（展示）——落地口径见上方 A/B/C 与 `document/design/ui-review-v1.md` §4。

## 服务器现状（2026-10-25 19:56 接管后）

| 项    | 现状                                                             |
| ---- | -------------------------------------------------------------- |
| 容器   | 仅 `mk-mysql`（healthy）、`mk-redis`；80/443 空闲待网关                  |
| 目录   | `/opt/campus-market/`（compose、cert、data、jar、nginx、logs、sql）    |
| 数据库  | `campus_market` 已建 **23 表 / 84 索引对象 / 7 约束 / 42 条参数**，`ct_user` 已含 v1.1 三列；账号 `mk`（仅本库权限）；`3306` 只绑 `127.0.0.1` |
| 内存   | available ≈ 2.48 GB；**swap 2 G 已挂载**（清空前为 0）                   |
| 磁盘   | 可用 61 G（清理回收约 2.4 G）                                           |
| 证书   | `/etc/letsencrypt` 原样保留，有效至 2027-01-23；域名与 SSL **未清理**         |
| 商户证书 | `/opt/campus-market/certs/`（600 权限，复用同一商户号）                    |
| 备份   | `/opt/backup/pre-cleanup-20261025/`（78 MB，6 包校验通过）+ 旧整机包 1.8 G |

**唯一遗留待办（部署时执行，勿漏）**：启用 nginx 网关时，把 certbot 的 `authenticator` 从 `standalone` 改为 `nginx`，否则 80 端口被占后续期会失败。命令见架构文档 §7.5。
