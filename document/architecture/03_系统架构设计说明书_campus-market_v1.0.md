# 校园集市 campus-market · 系统架构设计说明书

| 项 | 内容 |
| --- | --- |
| 版本 | v1.1（2026-10-25，运行时由 Java 8 改为 **JDK 17**，见 ADR-007） |
| 阶段 | 阶段 3 · 系统架构设计（后续阶段 4 数据库、阶段 5 接口的前置） |
| 关联文档 | `PRD/00_产品方案说明书`、`PRD/01_需求规格说明书`（80 条 FR）、`design/design-contract.md`（视觉契约 v1.1） |
| 部署形态 | **单台阿里云 ECS 全量部署**（用户明确要求），与既有 `magic-senior`、`campus-trade` 并存 |
| 前置事实来源 | 2026-10-25 19:36 对本机 `101.37.78.97` 实测，非文档推测 |
| 决策记录 | 同目录 `adr/ADR-001` ~ `ADR-006` |

---

## 1. 架构约束（实测，不是假设）

这一节是全文档的地基。所有后面的取舍都受这几个数字约束，任何一条变化都要重跑容量测算。

> **2026-10-25 19:50 已按用户决定执行"服务器独占"改造**：清除 `magic-senior` 与 `campus-trade` 全部程序与数据，MySQL/Redis 交由本项目接管。下表为改造**后**的实测值；改造过程与回滚方式见 `04_服务器接管与清理记录_v1.0.md`。

| 维度 | 实测值 | 对架构的硬影响 |
| --- | --- | --- |
| 实例规格 | `ecs.u1-c1m2.large`，cn-hangzhou-g | 2 vCPU / 4 GB 标称 |
| 内存 | total 3499 MB，**available ≈ 2.48 GB，swap = 2 G（已补）** | 单 JVM 512M 堆后仍余 ~1.7 GB，可承受峰值；swap 防 OOM 误杀 MySQL |
| CPU | 2 vCPU，load average 0.08 | 单机多进程争 2 核，GC 与 MySQL 会互相拖慢 → 限制并发线程数 |
| 磁盘 | `/` 79 G，已用 15 G（含 2 G swapfile），**可用 61 G** | 本地存图可行，但要设 90 天清理；无独立数据盘 |
| 公网带宽 | 元数据仅给出内网 1 Gbps，**公网带宽需控制台确认** | 图片是最大带宽消耗，必须压缩到 ≤300 KB，列表用小图 |
| 运行时 | Docker 29.1.3；`docker-compose` **v1.29.2（带横杠）**；宿主 **OpenJDK 17.0.20.1**（无 JDK 8） | 部署脚本沿用原写法，不要写成 `docker compose`；后端按 **JDK 17 构建**，见 ADR-007 |
| MySQL | 容器 **`mk-mysql`**（mysql:8.0.27），buffer_pool **128 M**，`max_connections=151`，**仅监听 127.0.0.1:3306** | 单应用独占，按 schema 隔离 + 池上限 10 |
| 现有库 | **仅 `campus_market`（空库，utf8mb4）**；旧库已 dump 后删除 | 从零建模，无历史包袱 |
| Redis | 容器 **`mk-redis`**，`maxmemory 64 mb`，无宿主端口暴露 | 单应用独占；宿主原生 redis 已停用禁用 |
| 端口占用 | 仅 `3306`（loopback）；`8080/8081/8100` 全部释放 | 本项目取 **8082**，8081 亦可作为备选 |
| 80/443 | **当前无进程监听**（旧 nginx 已删） | 部署时由**宿主 nginx**接管，见 §7.2 |
| TLS 证书 | `CN=hyfastservice.com`，**实际有效期至 2027-01-23**（今日已续期）；旧挂载副本问题随旧目录删除而消失 | 域名与证书按要求**不清理**；续期机制保留，见 §7.5 |
| DNS | `hyfastservice.com` → 101.37.78.97；`market.hyfastservice.com` **仍不解析** | 子域方案**不可立即执行**，v1.0 走路径前缀 |
| 宿主 nginx | 已安装 `nginx 1.24.0`（systemd，当前 inactive） | 网关直接用它，`certbot` 的 `installer=nginx` 天然可用 |
| 备份 | `/opt/backup/pre-cleanup-20261025/`（78 MB，6 包全部 gzip 校验通过）+ 本地副本 | 旧项目可完整恢复 |
| 微信身份 | **复用 AppID `wx58e0b2c3308470af` + 商户号 `1707684859`**（旧项目已清，不再冲突） | 无注册等待；商户证书已迁移至 `/opt/campus-market/certs/` |

> 结论一句话：**这台机器的瓶颈仍是内存，但已从"随时可能被 OOM 杀掉"变成"可支撑单应用 + 峰值"**。架构第一目标仍是内存可控。

---

## 2. 架构目标与质量属性场景

只写"高可用、可扩展"没有意义，下面每条都给了可测判据，验收时按这个打勾。

| 编号 | 质量属性 | 场景（刺激 → 响应） | 判据 |
| --- | --- | --- | --- |
| QA-1 | 性能 | 首页列表首屏（本校在售 20 条） | P95 ≤ 500 ms（服务端），图片走 nginx 缓存 |
| QA-2 | 性能 | 下单 + 拉起支付 | 下单接口 P95 ≤ 400 ms，支付下单 ≤ 1.2 s（含微信往返） |
| QA-3 | 一致性 | 支付回调重复推送 5 次 | 订单状态只变一次，资金只加一次（唯一索引 + CAS 更新） |
| QA-4 | 可用性 | 微信回调服务重启中 | 回调重试后最终一致，不丢单（微信重推 + 本地对账兜底） |
| QA-5 | 内存 | 三应用同时在线 | 系统常驻 ≤ 2.9 GB，swap 使用 ≤ 300 MB，无 OOM 记录 |
| QA-6 | 安全 | 构造他校商品 ID 直接下单 | 100% 拒绝（学校不从前端入参取，只从 token 取） |
| QA-7 | 可维护 | 新增第 5 类业务 | 只加模块包 + 路由，不改 payment/settlement 内核 |
| QA-8 | 可观测 | 支付成功率异常下降 | 5 分钟内从日志/看板定位到具体错误码与订单号 |

---

## 3. 架构风格选型

### 3.1 三个候选与结论

| 方案 | 适合什么 | 在本机的实际后果 | 结论 |
| --- | --- | --- | --- |
| **A. 模块化单体**（单 Spring Boot 进程，包级分模块） | 小团队、领域边界清晰但不需要独立伸缩 | 1 个 JVM ≈ 768 MB；一次构建一次部署；跨模块事务简单 | ✅ **选它** |
| B. 微服务（order/payment/settlement 各自进程） | 团队自治、独立扩容 | 至少 4 个 JVM ≈ 2.4 GB，**本机内存直接崩**；还要加注册中心/网关 | ❌ 不选 |
| C. 事件驱动（MQ 解耦） | 异步流程多、削峰 | 需额外 RocketMQ/RabbitMQ（≥300 MB），且本项目峰值 QPS 约 40，用不上 | ❌ 本期不选，留演进 |

**理由（一句话）**：本项目的复杂度在**资金正确性**，不在并发规模。把复杂度花在"保证一笔钱只结一次"上，比花在"服务拆分"上收益高一个数量级；而拆分会立刻撞上 3.5 GB 内存墙。

### 3.2 单体不等于一坨

强制约束（评审时按此卡）：

- **按业务分包，不按技术分层分包**。`order` 包内自带 controller/service/mapper/dto，而不是顶层一个 `controller` 包塞所有。
- **模块间只允许通过 `xxxFacade` 接口调用**，禁止跨模块直接注入对方 Mapper。
- **payment / settlement 是被依赖方，不得反向依赖 order**（依赖方向单向，见 §6.2）。
- 单文件 ≤ 500 行（NFR-13 已约定），超了就说明职责没切干净。

---

## 4. 逻辑架构

### 4.1 C4-L1 系统上下文

```
                    ┌──────────────────────────┐
                    │  微信小程序（学生用户）    │
                    │  原生框架 · 23 页         │
                    └────────────┬─────────────┘
                                 │ HTTPS
┌──────────────┐      ┌──────────▼───────────┐      ┌─────────────────┐
│ 运营/客服人员 │─────▶│   校园集市平台        │◀────▶│ 微信开放平台      │
│ Vue3 管理后台 │HTTPS │  （本架构主体）        │      │ 登录/支付/订阅消息│
└──────────────┘      └──────────┬───────────┘      └─────────────────┘
                                 │
                    ┌────────────┼─────────────┐
                    ▼            ▼             ▼
              ┌─────────┐  ┌─────────┐  ┌──────────────┐
              │ MySQL 8 │  │  Redis  │  │ 本地文件存储   │
              │ 独立schema│  │ 独立db  │  │ /data/mk/upload│
              └─────────┘  └─────────┘  └──────────────┘
                                 │
                                 ▼
                        ┌──────────────────┐
                        │ AI 文本服务（外部）│  失败即回退规则模板
                        └──────────────────┘
```

### 4.2 C4-L2 容器视图（单机，2026-10-25 清理后）

```
┌──────────────────────────── ECS 101.37.78.97 ────────────────────────────┐
│                                                                          │
│  80/443 ┌──────────────────────────────────────────────────┐            │
│ ───────▶│  宿主 nginx（systemd）  唯一入口                   │            │
│         │  路径前缀路由 + TLS(/etc/letsencrypt) + 静态 + 上传 │            │
│         └───┬──────────────────────┬───────────────────────┘            │
│             │/mk/api/              │/mk/ 与 /mk/upload/                  │
│             ▼                      ▼                                     │
│      ┌─────────────┐        /opt/campus-market/nginx/html                │
│      │ mk-backend  │        /data/mk/upload                              │
│      │ 127.0.0.1:  │                                                      │
│      │ 8082        │                                                      │
│      │ 512M heap   │                                                      │
│      └──┬───────┬──┘                                                      │
│         │       │                                                        │
│         ▼       ▼                                                        │
│   ┌──────────┐ ┌───────────┐                                             │
│   │ mk-mysql │ │ mk-redis  │   均在 mk-net 内，不对外暴露端口              │
│   │ :3306    │ │ :6379     │   仅 mysql 绑 127.0.0.1:3306 供运维排查       │
│   └──────────┘ └───────────┘                                             │
│                                                                          │
│  /data/mk/upload  ← 商品图/凭证图（容器只写这一处）                        │
│  /opt/campus-market/logs  ← 应用日志，按天滚动                             │
└──────────────────────────────────────────────────────────────────────────┘
```

**要点**：
- 网关用**宿主 nginx**：`certbot` 的 `installer=nginx` 可直接 reload，避免"容器看不到新证书"这类问题（这正是旧部署 10-27 会断的根因）。
- 全机只有本项目一套服务，不再需要多项目分流；`/mk/` 前缀保留，用于给未来的 C 端 H5 或活动页留位。
- MySQL / Redis 由本项目 compose 接管（`mk-mysql` / `mk-redis`），数据目录在 `/opt/campus-market/data/`，不再依赖其他项目目录。

### 4.3 C4-L3 组件（mk-backend 内部）

```
mk-backend
├── common        统一响应体 / 错误码 / 异常处理 / 工具 / 金额计算（PlatformFee）
├── config        数据源、Redis、微信、线程池、拦截器、Swagger
├── auth          微信登录、JWT 签发校验、用户档案、学校绑定
├── school        学校列表、启用停用、切校校验
├── catalog       商品发布/编辑/上下架/详情/列表/搜索/收藏
├── wanted        求购发布/列表/详情/关闭/命中匹配
├── trade         订单创建、状态机、超时关单、确认收货、凭证
├── payment       预支付、回调验签、退款申请、微信账单
├── settlement    服务费计算、结算单、商家转账、重试
├── message       站内消息、订阅消息发送、频控
├── alert         订阅（关键词/分类/收藏降价）、扫描与推送
├── ai            AI 发布助手（外部调用 + 规则兜底）
├── admin         管理端接口（审核、仲裁、看板、参数、RBAC）
└── job           定时任务（关单/自动确认/结算重试/提醒扫描/对账）
```

---

## 5. 关键流程设计

### 5.1 下单与支付（含幂等点）

```
小程序            mk-backend                     微信支付
  │  1 创建订单      │                              │
  ├─────────────────▶│ 校验：登录/学校/商品在售/非自购  │
  │                  │ 锁价：服务费按下单时刻算好落库    │
  │                  │ 库存：1 件商品用 CAS 抢占         │
  │                  │ 写 order(status=WAIT_PAY)      │
  │  2 返回 orderNo   │                              │
  │◀─────────────────┤                              │
  │  3 请求预支付     │                              │
  ├─────────────────▶│ 用 orderNo 作为 out_trade_no    │
  │                  ├──── /v3/pay/transactions/jsapi ─▶│
  │                  │◀──── prepay_id ───────────────┤
  │  4 返回签名参数    │                              │
  │◀─────────────────┤                              │
  │  5 wx.requestPayment ────────────────────────────▶│
  │                  │  6 回调（可能重复/乱序）          │
  │                  │◀───────────────────────────────┤
  │                  │ 验签 → 金额核对 → CAS 改状态     │
  │                  │ WAIT_PAY → WAIT_DELIVER        │
  │                  │ 幂等：update ... where status=  │
```

**三个必须做对的点**：
1. `out_trade_no` 直接用 `order_no`（`CM` + yyyyMMddHHmmss + 6 位随机），天然防重。
2. 回调**不信任回调里的金额**，与本地 `total_amount` 比对，不等则告警并拒绝改状态。
3. 状态流转全部用 `update ... where trade_status = '旧值'`，影响行数 0 即视为已处理，直接返回成功（微信会重推）。

### 5.2 确认收货 → 结算转账

```
买家点确认收货
  └─▶ trade: WAIT_CONFIRM → FINISHED（CAS）
        └─▶ settlement: 生成 ms_settlement(status=PENDING)
              ├ 金额 = 已锁定的 settlement_amount（不重算）
              └ job 每分钟扫 PENDING：
                    ├ 组装转账单 out_bill_no = ST + 日期 + 序号（唯一索引）
                    ├ 调 /v3/fund-app/mch-transfer/transfer-bills
                    ├ 成功 → TRANSFER_SUCCESS；失败 → retry+1，retry<3 留着等下次
                    └ retry=3 → FAILED + 站内消息引导卖家「确认收款」
```

**为什么不复用 magic-senior 的同步结算**：同步转账把微信耗时压进"确认收货"这个用户请求里，一旦微信超时，用户看到失败但钱可能已转，且重试无幂等依据。**改成异步 + 唯一单据 + 定时重试**，代价是到账延迟 1 分钟内，换来的是不会重付。

### 5.3 定时任务矩阵

| 任务 | 频率 | 单次范围 | 幂等依据 |
| --- | --- | --- | --- |
| 关闭超时未支付 | 60 s | `trade_status=WAIT_PAY and pay_expire_time < now()` | CAS + `cancel_reason='TIMEOUT'` |
| 自动确认收货 | 5 min | `WAIT_CONFIRM and auto_confirm_time < now()` | 同上，走同一 `confirm` 服务方法 |
| 结算转账重试 | 60 s | `settlement_status in (PENDING, TRANSFERING)` | `out_bill_no` 唯一索引 |
| 提醒扫描与推送 | 5 min | 订阅表增量 | `alert_log` 唯一键 (user_id, biz_type, biz_id, 日期) |
| 求购过期 | 每小时 | `status=ACTIVE and expire_time < now()` | CAS |
| 日对账 | 每日 02:10 | 前一日订单 vs 微信账单 | 差异表 `ms_recon_diff` |

**单实例约束**：本机只有一个 mk-backend 实例，`@Scheduled` 天然不重复；但为**滚动重启不并发**，所有任务入口统一加 Redis `SETNX mk:job:{name} ttl=运行时长×2`，拿不到锁直接跳过。

### 5.4 AI 发布助手（失败不影响发布）

```
用户输入一句话/语音
  └─▶ POST /mk/api/ai/suggest
        ├ 规则先行：类目关键词词典 + 价格区间（本地，0 ms）
        ├ 调模型（超时 8 s）→ 成功则覆盖标题/描述/建议价
        └ 任何异常 → 返回规则结果，标记 source=RULE
  └─▶ 前端只填表单，**永不自动提交**
```

---

## 6. 模块划分与依赖规则

### 6.1 模块清单

| 模块 | 职责 | 对外 Facade | 依赖 |
| --- | --- | --- | --- |
| common | 响应体、错误码、金额、雪花号、工具 | `ApiResult`、`PlatformFeeCalculator` | 无 |
| auth | 登录、JWT、用户、学校绑定 | `AuthFacade.getCurrentUser()` | common |
| school | 学校主数据 | `SchoolFacade.isEnabled()` | common |
| catalog | 商品全生命周期 | `CatalogFacade.getSellable(id)`、`lockForOrder()` | common, school |
| wanted | 求购 | `WantedFacade.matchOnPublish()` | common, school |
| trade | 订单状态机 | `TradeFacade.confirm()`、`cancel()` | catalog, common |
| payment | 支付/退款/对账 | `PaymentFacade.prepay()`、`refund()` | trade |
| settlement | 服务费、结算、转账 | `SettlementFacade.createOnFinish()` | trade, common |
| message | 站内信 + 订阅消息 | `MessageFacade.send()` | 无 |
| alert | 订阅与提醒 | `AlertFacade.onProductPublished()` | catalog, wanted, message |
| ai | 智能填写 | `AiFacade.suggest()` | common |
| admin | 后台接口 | — | 全部（只读为主） |

### 6.2 依赖方向（单向，违反即架构腐化）

```
admin ──▶ (所有)
alert ──▶ catalog, wanted, message
settlement ──▶ trade, message
payment ──▶ trade, message
trade ──▶ catalog, school, message
catalog ──▶ school
wanted ──▶ school
auth ──▶ school
common ◀── 所有（common 不依赖任何人）
```

**硬规则**：`payment` 与 `settlement` 之间**不互相依赖**。退款由 payment 处理，退款的"结算已发生"判断通过 `SettlementFacade.isSettled(orderId)` 单向查询，避免循环。

---

## 7. 部署架构

### 7.1 端口与目录规划

| 用途 | 端口 | 绑定 | 备注 |
| --- | --- | --- | --- |
| 网关 HTTP/HTTPS | 80 / 443 | 0.0.0.0 | **宿主 nginx（systemd）** |
| mk-backend | 8082 | 127.0.0.1 | 只经网关访问（8081/8080 已随旧项目释放） |
| MySQL | 3306 | **127.0.0.1** | 已收紧，不再对公网开放 |
| Redis | 6379 | 仅 `mk-net` | 不再映射宿主端口（旧的 6397 映射已随旧 compose 消失） |

```
/opt/campus-market/            # 2026-10-25 已建成
├── docker-compose.yml         # mysql + redis（后续追加 backend）
├── .env                       # 600：root/redis 密码 + mk 库账号
├── certs/                     # 微信支付商户证书（apiclient_*.pem、pub_key.pem）
├── data/mysql/                # MySQL 数据（自 /opt/magicsenior 迁入）
├── data/redis/                # Redis AOF 数据（同上）
├── jar/                       # mk-backend.jar
├── nginx/html/                # 管理端 dist（国内 nginx 直接读）
├── logs/                      # 应用日志
└── sql/                       # 幂等 DDL

/data/mk/upload/{product,proof,avatar}/   商品图/凭证图/头像
/opt/backup/pre-cleanup-20261025/         旧项目全量备份（78 MB，可恢复）
/etc/nginx/conf.d/campus-market.conf      网关配置（宿主，非项目目录）
```

> ⚠️ **目录归属已反转**：旧部署把 MySQL/Redis 数据放在 `/opt/magicsenior/data/`（bind mount，不是 volume）。本次已 `mv` 到 `/opt/campus-market/data/` 并由新 compose 接管——**今后删任何目录前先确认它不在这条路径下**。

### 7.2 统一网关路由表（宿主 nginx）

| location | 目标 | 说明 |
| --- | --- | --- |
| `/mk/api/` | `http://127.0.0.1:8082/api/` | 小程序 API |
| `/mk/upload/` | `alias /data/mk/upload/`，30d 缓存 | 图片 |
| `/mk/` | `alias /opt/campus-market/nginx/html/` + `try_files` | 管理端 SPA |
| `/` | 302 → `/mk/` | 根路径归本项目（后续可换落地页） |

**微信回调地址**（必须在商户平台/小程序后台配置）：
```
支付：https://hyfastservice.com/mk/api/payment/notify
退款：https://hyfastservice.com/mk/api/payment/refund/notify
转账：https://hyfastservice.com/mk/api/settlement/notify
```

> 用路径前缀而非子域的唯一代价：**Cookie/JWT 作用域与根域共享**。本项目用 Header 传 token（不用 Cookie），所以无影响；子域方案等 DNS 就绪后可平滑切换（只改 `server_name` + `proxy_pass` 前缀）。

### 7.3 资源预算（关键，独占后）

| 组件 | 限额 | 依据 |
| --- | --- | --- |
| OS + docker daemon | 350 MB | 实测可用差值反推 |
| MySQL（`mk-mysql`） | 460 MB | 实测；buffer_pool 128 M，`max_connections` 151 |
| Redis（`mk-redis`） | 64 MB | `maxmemory 64mb` + `allkeys-lru` |
| 宿主 nginx | 32 MB | 静态 + 反代 |
| **mk-backend** | **880 MB** | `-Xmx512m` + Metaspace 256 M（JDK 17 需更大）+ 线程栈 + CodeCache |
| **合计** | **≈ 1.79 GB** | 剩余约 1.7 GB（含 2 G swap 兜底），可支撑峰值 |

对比清理前：三项目并存时预计 2.9 GB 必触发 OOM；独占后**余量接近一倍**，这才敢把堆定在 512 M。

> JDK 17 比 JDK 8 的多出约 110 MB：Metaspace 更大（jakarta + 反射元数据）、CodeCache 上限更高、G1 的 remember set 常驻。**这是换 JDK 17 必须一起调的数字**，照抄 JDK 8 的 768 M 会在启动 3 分钟后被判 OOM。

JVM 参数（写进 compose 的 `JAVA_OPTS`）：
```
-Xms256m -Xmx512m -XX:MaxMetaspaceSize=256m -Xss512k
-XX:+UseG1GC -XX:MaxGCPauseMillis=200
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/opt/campus-market/logs
-XX:+ExitOnOutOfMemoryError
-Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8
-Djava.security.egd=file:/dev/./urandom
```
**`ExitOnOutOfMemoryError` 是 JDK 17 环境下新增的**：堆打满时不硬撑，直接退出让 `restart: always` 拉起——僵而不死的 JVM 比崩溃更难查，且会一直占着 880 M 不放。

**`-Xms` 故意不等于 `-Xmx`**：2026-10-25 实测（空应用，NMT committed）——`-Xms512m` 时进程提交 **743 MB**，而堆里实际只用了 **163 MB**，Metaspace 49 MB。开销上 512 M 堆是"占着不干活"；改成 `-Xms256m` 后 G1 按需增长、空闲时把内存还给 OS。这台机器只有 3.5 GB，省下的 256 MB 就是 MySQL `buffer_pool` 的空间。

**docker healthcheck 必须用 liveness，不能用整体 health**（实测）：
```yaml
healthcheck:
  test: ["CMD", "wget", "-qO-", "http://127.0.0.1:8082/mk/api/actuator/health/liveness"]
```
`/actuator/health` 在 Redis 或 MySQL 不可用时返回 **DOWN**；若拿它当 healthcheck，Redis 重启 3 秒就会让容器被判死重启，形成"依赖抖动 → 应用连环重启"。`liveness` 只看进程自身（实测 UP）。同时约定 `readiness` 组要显式纳入 `db,redis`，用于发布期判断能否接流量。

**swap 必须加**（当前为 0，这是最危险的配置）：
```bash
fallocate -l 2G /swapfile && chmod 600 /swapfile
mkswap /swapfile && swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab
sysctl -w vm.swappiness=10
```
理由：3.5 GB 无 swap，任一 JVM 瞬时超限就触发 OOM Killer，而被杀的**通常是 MySQL**（RSS 最大），表现为"数据库忽然连不上"，排查成本极高。

### 7.4 构建产物

| 产物 | 构建 | 运行 |
| --- | --- | --- |
| `mk-backend.jar` | Maven，`spring-boot-starter-parent:3.5.16` + `<maven.compiler.release>17</maven.compiler.release>` | `eclipse-temurin:17-jre-jammy` |
| 管理端 dist | Vite build → 静态文件 | nginx 直接托管 |
| 小程序 | 微信开发者工具上传 | — |

**为什么用 `release` 而不是 `source/target`**：`source/target=17` 只限制语法级别，代码仍可能调到编译期 JDK 里"存在但运行时会缺失"的 API；`<release>17</release>` 会用 JDK 17 的 API 签名表做校验。本机 `17.0.19`、服务器 `17.0.20.1`、镜像 `17-jre` 三者版本面一致，编译通过即运行可用。

**构建环境已就绪**：本机默认 JDK 已是 17（`/opt/homebrew`），服务器也有 17.0.20.1，**无需再装 JDK 8**。镜像 `eclipse-temurin:17-jre-jammy` 首次构建需拉取（约 90 MB），可提前 `docker pull` 预热。

---

### 7.5 证书与密钥（已随清理解决，但有一条待办）

**清理前的真实故障**：证书续期是成功的（真实证书已到 2027-01-23），但 `ms-nginx` 挂载的是 `/opt/magicsenior/certs/letsencrypt/` 这个 7 月 29 日的老副本（2026-10-27 到期），且 `renewal-hooks/deploy/` 为空，续期后不会同步。10-27 之后 HTTPS 会全断，微信回调全失败，现象是"支付成功但订单不动"。

**现在的做法（根治）**：网关改用**宿主 nginx**，配置里直接写
```nginx
ssl_certificate     /etc/letsencrypt/live/hyfastservice.com/fullchain.pem;
ssl_certificate_key /etc/letsencrypt/live/hyfastservice.com/privkey.pem;
```
不再有任何"副本"，`certbot` 续期后由 `installer=nginx` 直接 reload，问题从根上消失。域名与证书按要求**原样保留**，未重签、未迁移。

**部署时必做（1 条命令，务必别漏）**：当前 renewal 配置是 `authenticator = standalone`，它要求**独占 80 端口**。一旦 nginx 起来并占了 80，`certbot renew` 会失败。所以在启用网关的同一次操作里改成 nginx 认证：

```bash
sed -i 's/^authenticator = standalone/authenticator = nginx/' \
  /etc/letsencrypt/renewal/hyfastservice.com.conf
certbot renew --dry-run          # 必须看到 "Congratulations, all simulated renewals succeeded"
```

**上线检查项**：
1. `openssl s_client -connect hyfastservice.com:443 -servername hyfastservice.com </dev/null 2>/dev/null | openssl x509 -noout -dates` —— 与 `/etc/letsencrypt/live/` 的 notAfter 一致；
2. 证书剩余 < 30 天时告警（`certbot.timer` 每天 05:20 跑，机制本身正常）；
3. 续期后确认 nginx 已 reload（`systemctl show nginx -p ActiveEnterTimestamp` 或看 access log）。

---

## 8. 数据架构

### 8.1 隔离策略

| 资源 | 隔离方式 | 说明 |
| --- | --- | --- |
| MySQL | 独立 schema `campus_market`，独立账号 `mk`，只授权本 schema | 不共用 root；`GRANT ALL ON campus_market.* TO 'mk'@'%'`（已建） |
| 连接池 | HikariCP `maximum-pool-size=10`、`minimum-idle=2` | 单应用 ≤ 10，远低于 151 |
| Redis | 独立 db index `3`，key 统一前缀 `mk:` | 独占实例，前缀与 db 仍保留（便于未来接第 2 个应用时零改造） |
| 文件 | `/data/mk/upload`，按 `product/proof/avatar` 分目录，文件名 UUID | 与旧项目目录已彻底分离 |

### 8.2 缓存策略（只缓存"读多写少且可容忍短暂过期"）

| key | 内容 | TTL | 失效 |
| --- | --- | --- | --- |
| `mk:school:list` | 启用学校列表 | 30 min | 后台改学校时删 |
| `mk:category:tree` | 分类树 | 1 h | 后台改分类时删 |
| `mk:product:detail:{id}` | 详情 | 5 min | 编辑/下架时删 |
| `mk:cfg:{key}` | 参数（费率等） | 5 min | 后台改参数时删 |
| `mk:lock:job:{name}` | 任务锁 | 运行时长×2 | 自动 |
| `mk:rate:{uid}:{action}` | 限流计数 | 窗口期 | 自动 |

**不缓存**：订单、结算、余额、消息未读数——这些必须强一致，宁可多查一次库。

### 8.3 备份与清理

- `mysqldump --single-transaction campus_market > /opt/backup/mk-$(date +%F).sql`，随后 `gzip`，每日 03:00，**保留 14 天**（与数据库设计说明书 §11 一致）+ 每周拉回本地一份。
- 上传目录每周 tar 一次，保留 4 周；图片保留 90 天后清理已下架商品图（需 `status=5` 逻辑删除标记）。
- 日志 logback 按天滚动，保留 15 天，单文件 ≤ 100 MB。

### 8.4 容量测算（单校 1 万学生）

| 项 | 估算 |
| --- | --- |
| 注册用户 | 6,000（60% 转化） |
| DAU | 1,200（20%） |
| 峰值 QPS | 40（开学季首页刷新 + 列表） |
| 日新增商品 | 150 件 × 4 图 × 300 KB ≈ 180 MB/日 |
| 图片年增量 | ≈ 65 GB → **60 GB 可用磁盘偏紧，必须压缩 + 90 天清理** |
| 单表量级（1 年 / 22 校） | `ct_order` ≈ 1.5 万行、`ct_product` ≈ 8 万行、`ct_message` ≈ 60 万行 |

> 图片是本机最大的容量风险源，不是数据库。控制手段：上传前压到长边 1280 / ≤300 KB，列表用 `?w=400` 变体（或前端懒加载原图缩略）。
>
> **表结构以 `document/database/05_数据库设计说明书_campus-market_v1.0.md` 为准**（23 表已落库）。本节只给量级与隔离策略，字段级规则不在此重复。

---

## 9. 集成设计

### 9.1 微信登录

```
wx.login → code → 后端 /sns/jscode2session → openid + session_key
  ├ 查 ms_user（openid）→ 有则签发 JWT
  └ 无则 建用户（无学校）→ 前端引导选校 → 绑定学校
JWT payload: uid, schoolId, exp(7d)；不放 openid 明文
```
**关键**：`schoolId` 进 JWT 并在**切校时重新签发**，业务侧一律 `SecurityContext.getSchoolId()`，**任何接口都不接受前端传 schoolId 作为数据边界**（QA-6）。

### 9.2 微信支付 V3

| 环节 | 接口 | 要点 |
| --- | --- | --- |
| 预支付 | `/v3/pay/transactions/jsapi` | `out_trade_no=order_no`；`notify_url` 见 §7.2 |
| 回调 | 本地 `/api/payment/notify` | 用平台公钥验签 → 解密 → 金额核对 → CAS |
| 查单 | `/v3/pay/transactions/out-trade-no/{no}` | 用户报"付了没成功"时手查 |
| 退款 | `/v3/refund/domestic/refunds` | 最小 0.01 元；`out_refund_no` 唯一 |
| 转账 | `/v3/fund-app/mch-transfer/transfer-bills` | 最小 0.1 元；`out_bill_no` 唯一；单据 24 h 过期需重发 |
| 对账 | `/v3/bill/tradebill` | 日对账，差异入 `ms_recon_diff` |

**签名方式**：请求签名用商户私钥（`apiclient_key.pem`），回调用微信平台公钥（`pub_key.pem` + `PUB_KEY_ID`）。原项目已验证这套证书可用，直接只读挂载复用。

### 9.3 AI 服务

- 走 **OpenAI 兼容接口**（百炼/火山同一套协议），后端内置轻量客户端，**不新增 Python 容器**（省 150 MB，ADR-005）。
- 超时 8 s（前端 10 s），失败/超时/内容异常一律回退规则模板，`source` 字段标记来源供后续评估采纳率。
- 不在服务端拼接用户敏感信息，仅传标题草稿与类目。

### 9.4 订阅消息

- 3 个模板：降价提醒、求购命中、订单待确认。
- **一次性订阅**语义：每次授权只能发一条，所以后端维护 `ms_msg_quota` 计数，前端在收藏/搜索/下单时累积授权。
- 硬约束：每用户每日 ≤3 条、22:00–08:00 不发、总开关关闭即不查库。

---

## 10. 可靠性与一致性

### 10.1 幂等矩阵

| 操作 | 幂等键 | 实现 |
| --- | --- | --- |
| 创建订单 | `(buyer_id, product_id)` + 商品状态 CAS | 同商品重复下单返回已有未支付单 |
| 支付回调 | `out_trade_no` | 状态 CAS，重复返回 SUCCESS |
| 退款 | `out_refund_no` 唯一索引 | 重复请求返回首次结果 |
| 结算转账 | `out_bill_no` 唯一索引 | 重试用同一单号 |
| 确认收货 | `order_no + trade_status` | CAS，二次点击无副作用 |
| 上传凭证 | `(order_id, sha256)` | 同图不重复落盘 |

### 10.2 失败处理分级

| 场景 | 处理 | 用户感知 |
| --- | --- | --- |
| 微信转账超时 | 保持 TRANSFERING，定时查单 | "结算处理中" |
| 微信转账明确失败 | retry+1，3 次后 FAILED + 引导卖家确认收款 | 消息 + 收入页提示 |
| 回调验签失败 | 400 + 告警日志 | 无（微信会重推） |
| AI 超时 | 规则模板 | 无感 |
| Redis 不可用 | 限流降级为本地计数，锁降级为 DB 行锁 | 无感 |
| MySQL 连接池满 | 快速失败 + 5xx 统一文案 | "稍后重试" |

### 10.3 对账

每日 02:10：拉前一日微信账单 → 与本地 `ms_order`/`ms_settlement` 双向比对 → 差异写 `ms_recon_diff`（类型：本地有微信无 / 微信有本地无 / 金额不等）→ 后台「对账差异」列表人工处理。**这是资金类系统的最后一道防线，不是可选项。**

---

## 11. 安全设计

| 面 | 措施 |
| --- | --- |
| 认证 | 微信 openid 登录 → JWT（7 天），Header `Authorization: Bearer` |
| 越权（横向） | 所有订单/商品操作校验 `owner_id`；学校边界取自 token |
| 越权（纵向） | 管理端 RBAC，接口级 `@RequirePerm`，菜单/按钮权限分离 |
| 回调伪造 | 微信平台公钥验签 + 时间戳 5 分钟内 + 金额比对 |
| 上传安全 | 白名单 `jpg/png/webp`、≤5 MB、重命名 UUID、**不解析 EXIF 之外的元数据**、图片二次编码去除脚本 |
| 限流 | Redis 令牌桶：发布 10/日、下单 20/时、搜索 60/分、AI 20/日 |
| 敏感数据 | 手机号脱敏展示（`138****5721`），日志不打印手机号/openid 全量 |
| 管理端 | 独立登录 + 强制改初始密码 + 操作日志（前后值）+ 登录失败 5 次锁定 |
| 依赖 | 禁用 Swagger 生产暴露（`springfox.documentation.enabled=false`） |
| 数据库暴露 | ✅ 已收紧：`mk-mysql` 只绑 `127.0.0.1:3306`，Redis 不映射宿主端口，应用用专用账号 `mk`（仅 `campus_market`） |

---

## 12. 可观测性

### 12.1 日志

```
格式：[traceId] [uid] [schoolId] [module] level - message
输出：/opt/campus-market/logs/mk-backend.{yyyy-MM-dd}.log，按天滚动，保留 15 天
traceId：网关生成 X-Request-Id → 后端 MDC → 响应头回传
```
必打日志点：支付回调（含验签结果与金额）、状态流转（旧值→新值）、转账请求与响应原文、AI 调用耗时与来源、限流触发。

### 12.2 指标与告警阈值

| 指标 | 采集 | 告警线 |
| --- | --- | --- |
| 支付成功率 | 日/小时聚合 | < 90% 持续 10 min |
| 转账失败数 | `settlement` 统计 | ≥ 3 笔/小时 |
| 回调验签失败 | 日志计数 | ≥ 5 次/10 min（可能被扫） |
| 慢 SQL | MySQL `slow_query_log`（`long_query_time=1`）→ 文件；MyBatis 拦截器在应用日志打 >1 s 的语句 | ≥ 10 条/小时 |
| JVM 堆 | actuator | > 85% 持续 5 min |
| 磁盘 | `df` | > 80% |
| 定时任务未跑 | 任务表最后执行时间 | 超 3 倍周期 |

宿主无监控系统，v1.0 用"日志 + 后台看板 + 每日巡检脚本"兜底；接入 Prometheus 属 v1.2。

**不引 Druid**（见 ADR-007）：连接池用 HikariCP，慢 SQL 靠 MySQL 自身 `slow_query_log` + 应用层 MyBatis `Interceptor` 计时。代价是没有 Druid 那个 SQL 统计控制台，收益是少 1 个依赖、少一份常驻内存——在 880 M 的预算里每一份都算数。

---

## 13. 非功能需求映射

| NFR | 要求 | 实现手段 | 验证 |
| --- | --- | --- | --- |
| NFR-01 性能 | 首页 P95 ≤ 500 ms | 组合索引 + Redis 分类/学校缓存 + 图片分离 | JMeter 50 并发 |
| NFR-02 并发 | 峰值 40 QPS | 单实例 Tomcat max-threads 200 | 压测 |
| NFR-03 可用性 | 99%（非 SLA） | restart=always + 健康检查 + swap | 重启演练 |
| NFR-04 数据安全 | 资金零差错 | 唯一索引 + CAS + 日对账 | 幂等用例 |
| NFR-05 兼容 | iOS/Android 微信最新两版 | 基础库 2.30+，不用新 API | 真机 |
| NFR-06 图片 | 首屏 ≤ 1.5 s（4G） | 压缩 + CDN 无关的 nginx 缓存 | Lighthouse |
| NFR-07 可维护 | 单文件 ≤ 500 行 | 包级模块 + Facade | Review |
| NFR-08 部署 | 单机一键 | compose + 脚本 | 演练 |

---

## 14. 演进路线（何时拆、拆什么）

| 触发条件 | 动作 | 成本 |
| --- | --- | --- |
| 单校日订单 > 200 或 QPS > 150 | 把 mk-backend 提到 2 实例 + nginx 轮询（需先抽走 `@Scheduled` 到独立 job 进程） | 0.5 人日 |
| 图片月增 > 20 GB | 迁 OSS + CDN，`/mk/upload/` 301 到 OSS 域名 | 1 人日 |
| 多校 > 20 所且跨校需求出现 | 引入校维度分片（非分库，先加 `school_id` 到所有查询索引首位） | 2 人日 |
| 结算量与退款量增长到需人工介入 | 拆 settlement 为独立服务 + 事件驱动 | 5 人日 + 1 个 MQ |
| **不建议**做的演进 | 上 Kubernetes、上微服务注册中心 | 本机 2 核 4 G 无意义 |

---

## 15. 交付与发布流程

```
本地：mvn clean package -DskipTests → mk-backend.jar
      npm run build → dist/
      ↓ scp（sshpass，原项目同款）
服务器：/opt/campus-market/jar/ 与 nginx/html/
      ↓
docker-compose up -d mk-backend   （jar 只读挂载，不重建镜像）
nginx -s reload
      ↓
验证：/actuator/health、首页接口、支付回调可达性
回滚：保留上一版 jar 为 mk-backend.jar.bak-YYYYMMDDHHmm，替换后 restart
```

**发布铁律（沿用原项目教训）**：DDL 必须与代码同批。`Document/sql/` 有脚本 ≠ 生产已执行，每次发版跑一遍"mapper 引用的表 vs 生产 `show tables`"差集。

---

## 16. 决策记录索引

| ADR | 决策 | 关键取舍 |
| --- | --- | --- |
| ADR-001 | 模块化单体，不拆微服务 | 换来内存可控与事务简单，牺牲独立伸缩 |
| ADR-002 | MySQL 由本项目接管，独立 schema `campus_market` + 账号 `mk` | 省 400 MB 新实例，接受单实例故障域（现已独占到无"域"可共享） |
| ADR-003 | 路径前缀 `/mk/`；**修正：网关改用宿主 nginx，不再用容器** | 与 certbot 原生集成，牺牲容器化一致性 |
| ADR-004 | Redis 由本项目接管，独立 db 3 + `mk:` 前缀 | 省一个容器，保留逻辑隔离以备未来接第 2 个应用 |
| ADR-005 | AI 内置轻客户端 + 规则兜底，不新增 Python 服务 | 省 150 MB，牺牲提示词复用 |
| ADR-006 | 文件存本地磁盘，不接 OSS | 省成本与密钥管理，接受磁盘压力与迁移成本 |
| ADR-007 | 运行时 **JDK 17 + Spring Boot 3.5.16**，不升 4.x | 依赖链完整可用（MyBatis 3.0.4 仅支持到 Boot 3.5），牺牲安全补丁期换稳定交付；因 SB4 的 MyBatis starter 尚未发布 |

> 2026-10-25 服务器独占改造后，ADR-002/003/004 已就地追加 Amendment（见各自文件末尾）。**ADR-007 取代初版"Java 8 + Spring Boot 2.7.18"的全部相关表述。**

---

## 17. 上线前阻塞项（2026-10-25 清理后复核）

| # | 项 | 现状 | 影响 | 处理 |
| --- | --- | --- | --- | --- |
| ~~B1~~ | ~~证书副本 10-27 到期~~ | ✅ **已根除**：旧目录连同旧副本一起删除，网关改用宿主 nginx 直读 `/etc/letsencrypt`（证书实际有效至 2027-01-23） | — | 部署时改 `authenticator=nginx`，见 §7.5 |
| B2 | 80/443 无进程监听 | 宿主 nginx 已装但 inactive | 上线前必须起网关 | 部署阶段 |
| ~~B3~~ | ~~无 swap~~ | ✅ 已加 2 G（`/swapfile`，`swappiness=10`，已写 fstab 持久化） | — | — |
| B4 | `market.hyfastservice.com` 不解析 | 无 A 记录 | 子域不可用 → 用 `/mk/` 前缀 | 域名控制台加 A 记录（可延后，不阻塞） |
| ~~B5~~ | ~~AppID / 商户号冲突~~ | ✅ **已解除**：旧项目全部清除，AppID `wx58e0b2c3308470af` 与 mchid `1707684859` 由本项目独占复用 | — | 仅需在微信后台确认类目与小程序的服务器域名白名单 |
| ~~B6~~ | ~~MySQL 3306 对公网开放~~ | ✅ 已改绑 `127.0.0.1:3306`，Redis 不再映射宿主端口 | — | — |
| B7 | 二手交易类目资质 | 未确认 | 无法提审 | 资方/公司 |
| B8 | **Spring Boot 3.5 OSS 支持已结束**（2026-06-30） | 无安全补丁 | 框架层漏洞只能等商业订阅或升 SB4 | 不阻塞上线；每季度复查 `mybatis-spring-boot-starter` 是否发布 4.x（见 ADR-007 升级条件） |
| B9 | 镜像 `eclipse-temurin:17-jre-jammy` 未预热 | 首次构建需拉 ~90 MB | 首包部署慢 1–2 min | 部署前 `docker pull` 预热 |

---

## 18. 待确认（2026-10-25 复核后更新）

1. ~~管理端路径~~ → ✅ 已定：前端 `/mk/admin/`，后端接口 `/mk/api/admin/**`。
2. **AI 供应商**：⚠️ **本节初稿与实际不符，需确认**。备份里找到的是**阿里百炼** key（`sk-0ed7...`，`/opt/backup/pre-cleanup-20261025/env-ai-service.txt`），但原 `magic-senior` 生产实际调用的是**火山引擎 Coding Plan 专用端点**（`.../api/coding/v3`；用标准 `api/v3` 会报 `ModelNotOpen`），文本模型 `glm-5.3-flash`。两家都兼容 OpenAI 协议，但**端点、模型名、密钥格式完全不同**。不定则 AI 发布助手 v1 只走规则模板（可上线，效果打折）。
3. ~~图片上限~~ → ✅ 已定 5 MB/张，写入 `ct_config`。
4. ~~退款是否部分退款~~ → ✅ 已定：**只做全额**，`ct_refund.amount` 恒等于订单金额。
5. **备份保留期**：文档内 14 天与 90 天两处不一致，需统一（建议：服务器 14 天滚动 + 每周拉回本地一份，本地留 90 天）。
6. **数据库变更方式**：沿用 `sql/migrate/*.sql` 手工执行，还是引入 Flyway（启动自动迁移 + checksum + 版本表）？原项目踩过"脚本进仓库 ≠ 生产已执行"的坑。

---

**文档结束 · v1.1（运行时 JDK 17，见 ADR-007）· 下一步：阶段 6 编码（`mk-backend` 骨架 + 登录闭环）**
