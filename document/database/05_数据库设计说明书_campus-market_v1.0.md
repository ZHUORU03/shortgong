# 校园集市 campus-market · 数据库设计说明书 v1.1

| 项 | 内容 |
| --- | --- |
| 版本 | v1.1（2026-10-25）；v1.0 → v1.1 变更见下表 |
| 数据库 | MySQL **8.0.27**（容器 `mk-mysql`），库 `campus_market`，账号 `mk` |
| 字符集 | `utf8mb4` / `utf8mb4_0900_ai_ci`（全部 23 张表一致，已核验） |
| 引擎 | InnoDB（23/23） |
| 交付脚本 | `sql/schema.sql`（建表，幂等）、`sql/data.sql`（初始化，幂等）、`sql/migrate/`（增量） |
| 已执行 | ✅ 已在生产库执行并验证：23 表 / 84 个索引对象（23 主键 + 61 二级）/ 7 个 CHECK 约束 / 42 条参数 |
| 上游文档 | `01_需求规格说明书` §6 §7 §9 §10、`03_系统架构设计说明书` §8 |

**v1.1 变更（接口设计阶段回填，共 2 项）**

| 变更 | 内容 | 脚本 |
| --- | --- | --- |
| `ct_user` +3 列 | `alert_enabled` / `agreement_version` / `agreement_time`：提醒开关与协议同意从 Redis 改为落库 | `sql/migrate/20261025_v1.1_fee_visible_user_flags.sql` |
| `ct_config` +5 键 | 37 → 42 条：买家侧服务费可见性、商品联系方式限额、协议版本与两个协议地址 | 同上 |

表数量、索引数、CHECK 数均未变（三列均无索引、无默认值约束冲突）。

---

## 1. 设计目标与硬约束

| 约束 | 实测/取值 | 对设计的影响 |
| --- | --- | --- |
| 实例规格 | 2 vCPU / 3.5 GB，MySQL 与后端同机 | 不能靠加索引换性能，索引要能省掉 filesort 与临时表 |
| buffer_pool | 128 MB（`innodb_buffer_pool_size`） | 热数据必须**窄**：大字段拆表、`TEXT` 只出现在日志类字段 |
| 连接数 | `max_connections=151`，应用池 10 | 单 SQL 不能长事务、不能大范围锁 |
| 数据体量 | 单校日增商品 < 50、订单 < 50，三年总量 < 50 万行 | 不做分库分表，不做读写分离；把复杂度花在**正确性**上 |
| 时区 | 容器 `SYSTEM=CST(+08)`，`NOW()` 与北京时间一致 | 全表用 `DATETIME`（字面量），**不用 `TIMESTAMP`**；部署时固定 `--default-time-zone='+08:00'` |
| 一次写入量 | 单请求最多 1 商品 + 9 图 | 无大事务，`innodb_log_file_size` 默认即可 |

设计取向一句话：**这是一套「小数据量、强一致、资金敏感」的库**。所以索引求准不求多，约束尽量下沉到 DB，金额与状态不允许靠应用代码自觉。

---

## 2. 命名与字段规范

| 规则 | 约定 | 理由 |
| --- | --- | --- |
| 表前缀 | `ct_`（campus trade） | 与同实例历史表区分，`SHOW TABLES` 一眼可辨 |
| 主键 | `id BIGINT UNSIGNED AUTO_INCREMENT`（配置类用 `INT`） | 单机自增足够；订单另有业务号 `order_no` |
| 业务键 | `order_no` / `out_trade_no` / `refund_no` / `out_bill_no` 各建**唯一索引** | 这四个是资金幂等的最后一道闸 |
| 金额 | `DECIMAL(10,2)`，**禁用 FLOAT/DOUBLE** | 0.1 元在二进制浮点里无法精确表示，累加必出错 |
| 费率 | `DECIMAL(5,4)`（如 0.0200） | 保留 4 位，便于将来千分位费率 |
| 时间 | `DATETIME` + `DEFAULT CURRENT_TIMESTAMP` | `TIMESTAMP` 会随会话时区换算，跨时区读出来会差 8 小时 |
| 枚举 | `TINYINT` + 列注释写全枚举 | 不用 `ENUM` 类型：加值要 DDL，且排序按定义序号易错 |
| 布尔 | `TINYINT(0/1)`，命名 `is_xxx` / `xxx_enabled` | MySQL 无原生 BOOLEAN |
| 逻辑删除 | 用**状态位**（商品 `status=5`、用户 `status=2`），不加 `deleted` 列 | 业务查询永远带状态条件，多一个 `deleted` 只会多一个漏加的地方 |
| 图片/附件 | 只存 URL 与顺序，二进制进磁盘 | 图片进库会让 buffer_pool 瞬间失效 |
| 冗余 | 仅 3 处：订单里的 `school_id`、`product_title`、`product_cover` | 见 §8.2，均为「不可变快照」性质 |

---

## 3. 概念模型（ER）

```mermaid
erDiagram
    ct_school ||--o{ ct_product : "归属(不可变)"
    ct_school ||--o{ ct_wanted : "归属(不可变)"
    ct_school ||--o{ ct_user : "当前学校"

    ct_user ||--o{ ct_product : "发布"
    ct_user ||--o{ ct_order : "买入/卖出"
    ct_user ||--o{ ct_wanted : "求购"
    ct_user ||--o{ ct_favorite : "收藏"
    ct_user ||--o{ ct_message : "接收"
    ct_user ||--o{ ct_subscription : "订阅"
    ct_user ||--o{ ct_wx_quota : "订阅额度"

    ct_category ||--o{ ct_product : "分类"
    ct_category ||--o{ ct_wanted : "分类"

    ct_product ||--o{ ct_product_image : "1-9 图"
    ct_product ||--o{ ct_favorite : "被收藏"
    ct_product ||--o{ ct_order : "1:N(仅1个有效)"
    ct_product ||--o{ ct_product_share : "分享加权"

    ct_order ||--o{ ct_order_log : "状态留痕"
    ct_order ||--o{ ct_order_proof : "交付凭证"
    ct_order ||--|| ct_payment : "支付"
    ct_order ||--o| ct_refund : "退款(0..1 处理中)"
    ct_order ||--o| ct_settlement : "结算(1:1)"

    ct_role ||--o{ ct_admin : "角色"
    ct_admin ||--o{ ct_admin_log : "操作留痕"

    ct_order {
        bigint id PK
        varchar order_no UK "业务单号"
        decimal total_amount "成交价"
        decimal platform_fee "服务费"
        decimal settle_amount "应结"
        tinyint trade_status "0-6"
    }
    ct_product {
        bigint id PK
        int school_id "归属"
        decimal price "标价"
        tinyint status "0-5"
        datetime rank_time "排序时间"
    }
    ct_wanted {
        bigint id PK
        int school_id "归属"
        decimal budget_max "预算上限"
        tinyint status "0-4"
    }
    ct_settlement {
        bigint id PK
        bigint order_id UK
        varchar out_bill_no UK "转账幂等键"
        tinyint status "0-6"
    }
    ct_refund {
        bigint id PK
        varchar refund_no UK
        tinyint status "0-5"
    }
    ct_payment {
        bigint id PK
        varchar out_trade_no UK
        varchar transaction_id UK
    }
```

> 说明：ER 中省略了 `ct_alert_log`、`ct_ai_log`、`ct_config`、`ct_admin_log` 的连线，它们不与业务实体强关联（日志/配置类）。

---

## 4. 表清单（24 张）

| 域 | 表 | 说明 | 预估行数（1 年 / 1365 校） |
| --- | --- | --- | --- |
| 基础 | `ct_school` | 学校，隔离根 | 1365（教育部 2025 本科名单全量） |
| 基础 | `ct_category` | 一级分类 | 10 |
| 基础 | `ct_user` | 用户 | 3 万 |
| 基础 | `ct_user_wallet` | 卖家收款钱包（免确认授权，V8 新增） | 1 万 |
| 商品 | `ct_product` | 商品 | 8 万 |
| 商品 | `ct_product_image` | 商品图 | 40 万 |
| 交易 | `ct_order` | 订单 | 1.5 万 |
| 交易 | `ct_order_log` | 状态留痕 | 8 万 |
| 交易 | `ct_order_proof` | 交付凭证图 | 3 万 |
| 交易 | `ct_payment` | 支付记录（含回调原文） | 1.5 万 |
| 交易 | `ct_refund` | 退款单 | 500 |
| 交易 | `ct_settlement` | 结算单 | 1.4 万 |
| 触达 | `ct_message` | 站内消息 | 60 万（增长最快） |
| 触达 | `ct_favorite` | 收藏（= 降价订阅） | 5 万 |
| 触达 | `ct_wanted` | 求购 | 2 万 |
| 触达 | `ct_subscription` | 提醒订阅 | 6 万 |
| 触达 | `ct_alert_log` | 提醒发送记录 | 40 万 |
| 触达 | `ct_wx_quota` | 微信订阅额度 | 12 万 |
| 触达 | `ct_product_share` | 分享记录 | 10 万 |
| 触达 | `ct_ai_log` | AI 调用日志 | 10 万 |
| 后台 | `ct_role` | 角色 | 4 |
| 后台 | `ct_admin` | 管理员 | < 20 |
| 后台 | `ct_config` | 参数（键唯一） | 42 |
| 后台 | `ct_admin_log` | 后台操作日志 | 1 万 |

容量估算：最大表 `ct_message` 60 万行 × ~0.35 KB ≈ 210 MB，含索引约 400 MB；全库三年 < 1.2 GB。**磁盘不是约束，索引质量才是。**

---

## 5. 核心表字段字典（业务最易错的部分）

### 5.1 `ct_order`（订单）

| 字段 | 类型 | 规则 |
| --- | --- | --- |
| `order_no` | `VARCHAR(32)` | `CM` + `yyyyMMddHHmmss` + 6 位**进程内自增序号**（22 字符）；唯一。⚠️ v1.1 由「3 位随机」改为序号：3 位随机在同秒 20 单时碰撞率约 17%，改用 `AtomicInteger` 后单进程同秒不重复，跨实例由 `uk_order_no` 兜底（迁移见 Flyway `V2__order_no_comment.sql`，仅改注释） |
| `total_amount` | `DECIMAL(10,2)` | 成交价 = 买家实付（BR-01），**锁价** |
| `platform_fee` | `DECIMAL(10,2)` | 服务费，下单时按当时配置算好落库（BR-03） |
| `settle_amount` | `DECIMAL(10,2)` | = `total_amount - platform_fee`，**由 CHECK 强约束** |
| `fee_rate` | `DECIMAL(5,4)` | 锁价时的费率快照，对账时不用去翻历史配置 |
| `active_flag` | 生成列 | `trade_status IN (0,1,2,5) → 1`，否则 `NULL`；配合 `(product_id, active_flag)` 唯一键实现「一商品一有效订单」（BR-08） |
| `pay_expire_time` | `DATETIME` | 下单 + 30 min；**超时扫描的唯一判据** |
| `auto_confirm_time` | `DATETIME` | 卖家提交凭证 + 72 h |
| `contact_phone_cipher` / `_tail` | `VARBINARY` / `CHAR(4)` | 下单时快照；后 4 位供列表脱敏展示，避免逐行解密 |
| `confirm_type` | `TINYINT` | 0 未确认 / 1 买家手动 / 2 系统自动；统计自动确认率用 |

> 三个金额字段**不设默认值**，插入时必须显式给值 —— 让「忘记算服务费」变成 SQL 报错，而不是静默写 0。

### 5.2 `ct_settlement`（结算单）

`status`：0 待转账 / 1 转账中 / 2 待卖家确认 / 3 已到账 / 4 失败重试 / 5 转人工 / 6 已过期。
`out_bill_no` 唯一 —— 微信商家转账的幂等键，**同一单永远不会被转两次**。
`next_retry_time` 承担 10 min / 1 h / 6 h 的重试调度，扫描条件 `status=4 AND next_retry_time<=NOW()`。

**v1.1 新增（Flyway V8）**：

| 字段 | 类型 | 规则 |
| --- | --- | --- |
| `transfer_mode` | `VARCHAR(16) NULL` | `AUTH` 免确认转账 / `CONFIRM` 需收款人确认；发起转账时按卖家钱包授权状态落值，免确认被拒回落 `CONFIRM` 时原地更新 |
| `authorization_id` | `VARCHAR(64) NULL` | 免确认转账使用的微信 `authorization_id`（来自 `ct_user_wallet`）；`CONFIRM` 模式为 NULL |

> 两列只做审计与重试选路，不参与状态机；订单码值与结算 `status` 码值均未改动。

### 5.2.1 `ct_user_wallet`（卖家收款钱包，V8 新增）

| 字段 | 类型 | 规则 |
| --- | --- | --- |
| `user_id` | `BIGINT` | 唯一（`uk_user`），一用户一行 |
| `openid` | `VARCHAR(64)` | 建行时快照用户 openid，授权/转账都靠它定位收款人 |
| `transfer_auth_status` | `CHAR(1)` | 0 未授权 / 1 授权中 / 2 已授权；默认 0 |
| `out_authorization_no` | `VARCHAR(64)` | 我方授权单号，唯一（`uk_out_auth_no`）；每次重新发起换新号，旧号立即失效 |
| `authorization_id` | `VARCHAR(64)` | 微信授权成功下发的 ID，免确认转账的必填参数 |
| `auth_time` | `DATETIME` | 授权生效时间 |
| `last_transfer_no` / `last_transfer_time` | `VARCHAR(64)` / `DATETIME` | 最近一次免确认转账的 `out_bill_no` 与时间，排查用 |
| `fail_reason` | `VARCHAR(300)` | 授权失败/撤销原因 |
| `create_time` / `update_time` | `DATETIME` | 审计列 |

> 状态推进全部条件更新（`markGranted` 要求 `transfer_auth_status='1'`，`revoke` 要求 `='2'`），防止「授权回调」与「重置/撤销」并发时互相覆盖。


### 5.3 `ct_refund`（退款单）

`active_flag` 生成列同构：`status IN (0,1,2) → 1`，配合 `(order_id, active_flag)` 唯一键实现「一订单同时只有一笔处理中退款」（FR-412）。
`evidence` 用 `JSON` 存 URL 数组（最多 3 张），不建关联表 —— 查它的时候永远跟着退款单一起出来。

### 5.4 `ct_wanted`（求购）

求购**不产生订单、不产生资金**（BR-11），所以表里没有任何金额结算字段，只有 `budget_min` / `budget_max`。
`budget_max` 必填，`CHECK (budget_max > 0 AND (budget_min IS NULL OR budget_max >= budget_min))` 挡住倒挂。

### 5.5 `ct_product`（商品）

`rank_time` 是**排序时间**，不是发布时间：默认 = `create_time`；分享加权时被改写（见 §8.2）。
`status`：0 在售 / 1 已下架 / 2 交易中 / 3 已售出 / 4 违规下架 / 5 已删除 —— 逻辑删除即 `status=5`。
`cond_level` 而非 `condition`：`CONDITION` 是 MySQL 保留字（`DECLARE ... CONDITION`），直接用会到处要求反引号。

### 5.6 `ct_user`（v1.1 新增三列，与用户偏好/合规有关）

| 字段 | 类型 | 默认 | 规则 |
| --- | --- | --- | --- |
| `alert_enabled` | `TINYINT` | `1` | 提醒总开关。只对**订阅类**模板生效（`NEW_PRODUCT`/`PRICE_DROP`/`WANTED_HIT`）；`PAY_SUCCESS`/`TO_CONFIRM`/`REFUND_RESULT`/`SETTLE_ARRIVE` 属交易通知，关了也必须发 |
| `agreement_version` | `VARCHAR(16)` | `''` | 已同意的协议版本，**空串 = 从未同意**。判定「是否需重认」用**与 `mk.site.agreement.version` 比较**，不存布尔 |
| `agreement_time` | `DATETIME` | `NULL` | 最近一次同意时间，合规举证用 |

三条设计理由（都是"用 Redis 会踩"的地方）：

1. **不存 `is_agreed BOOLEAN`**：协议升版时必须批量刷布尔值，漏刷的用户会被判定为"已同意新协议"，等于伪造同意记录。存版本号则天然正确——新版本号一改，所有人的旧值都不再匹配。
2. **同意时间必须落库**：争议或监管问询时，"谁在何时同意了哪一版"是要拿出来的证据，缓存里的 TTL 数据不算。
3. **`alert_enabled` 落库**：Redis 清库/换实例会让用户"关掉的提醒自己又开了"，这是当场可感知的体验事故，成本只是一列。

> 三列都不建索引：查询永远按主键 `id` 命中（token 里带 `uid`），不存在"按开关状态筛用户"的场景；真要群发统计再走全表扫（3 万行，可接受）。

---

## 6. 索引设计与评审（附实测执行计划）

### 6.1 索引清单（全库 84 个索引对象＝23 个主键 + 61 个二级索引，下表只列关键项）

> **口径更正（v1.1）**：`COUNT(DISTINCT index_name)` 得 56 是**错的**——`uk_order`、`idx_seller_status_time` 这类同名索引在不同表里被合并成了一个。正确口径是 `COUNT(DISTINCT CONCAT(table_name,index_name))` = **84**。写码时按 84 对齐。

| 表 | 索引 | 服务的查询 |
| --- | --- | --- |
| `ct_product` | `idx_school_status_rank (school_id,status,rank_time)` | 首页信息流 |
| | `idx_school_cat_status_rank (school_id,category_id,status,rank_time)` | 分类页 |
| | `idx_seller_status (seller_id,status,create_time)` | 我的发布（按状态分组） |
| | `idx_school_sold (school_id,category_id,status,sold_time)` | AI 价格参考（近 90 天已成交） |
| `ct_order` | `uk_product_active (product_id,active_flag)` | 一商品一有效订单 |
| | `idx_buyer_status_time` / `idx_buyer_time` | 我买到的（按状态 / 全部） |
| | `idx_seller_status_time` / `idx_seller_time` | 我卖出的（按状态 / 全部） |
| | `idx_pay_expire (trade_status,pay_expire_time)` | 超时关单扫描 |
| | `idx_auto_confirm (trade_status,auto_confirm_time)` | 自动确认扫描 |
| `ct_settlement` | `uk_order` / `uk_out_bill_no` | 幂等 |
| | `idx_status_retry (status,next_retry_time)` | 转账重试调度 |
| | `idx_seller_status_time (seller_id,status,create_time)` | 我的收入（**本轮由 `(seller_id,status)` 修正而来**） |
| `ct_message` | `idx_user_read_time` | 未读数（覆盖索引） |
| `ct_alert_log` | `idx_user_biz_time` | 7 天去重（覆盖索引） |
| | `idx_user_date_channel` | 每日 ≤3 条频控 |
| `ct_favorite` | `uk_user_product` / `idx_product` | 收藏；降价 fanout |
| `ct_wanted` | `idx_school_status_time` / `idx_school_cat_status` / `idx_user_status` / `idx_status_expire` | 广场 / 分流 / 我的求购 / 过期扫描 |
| `ct_config` | `uk_config_key` | 参数直读（**唯一**，防重复行） |

### 6.2 实测执行计划（临时库造数：6000 商品 / 5000 订单 / 3000 求购 / 2 万消息 / 1 万收藏 / 3000 结算 / 2 万提醒）

| 查询 | 用到的索引 | 关键指标 | 结论 |
| --- | --- | --- | --- |
| 首页信息流 `school_id=1 AND status=0 ORDER BY rank_time DESC` | `idx_school_status_rank` | `type=ref`，`rows=245`，`Backward index scan`，**无 filesort**，0.107 ms | ✅ |
| 分类页 `+category_id=4` | `idx_school_cat_status_rank` | `key_len=9`（school+cat+status 全用上），倒序扫描，无 filesort | ✅ |
| 搜索 `title LIKE '%机械%'` | `idx_school_status_rank` | 只扫本校在售 245 行，`filtered=11.11%` | ⚠️ 见 §6.3 |
| 我的订单·全部（重度买家 406 单） | `idx_buyer_time` | `Backward index scan`，**无 filesort**，0.122 ms | ✅ |
| 我的订单·按状态 | `idx_buyer_status_time` | `key_len=9` 全用上，倒序，无 filesort | ✅ |
| 超时关单 `trade_status=0 AND pay_expire_time<NOW()` | `idx_pay_expire` | `type=range`，`Using index`（覆盖），0.108 ms | ✅ |
| 自动确认 `trade_status=2 AND auto_confirm_time<NOW()` | `idx_auto_confirm` | `range` + 覆盖索引 | ✅ |
| 求购广场 | `idx_school_status_time` | `rows=127`，`Using where`（过期过滤），无 filesort | ✅ |
| 消息未读数 | `idx_user_read_time` | `Using index`（不回表） | ✅ |
| 降价 fanout `favorite WHERE product_id=?` | `idx_product` | `rows=2` | ✅ |
| 我的收入 | `idx_seller_status_time` | 倒序扫描，**无 filesort**，0.085 ms | ✅（改索引前是 filesort） |
| 提醒去重（7 天内） | `idx_user_biz_time` | `key_len=22` 四列全用，覆盖索引 | ✅ |
| 深分页 `LIMIT 10 OFFSET 4000` | `idx_buyer_time` 全扫 | 2.4 ms + `Sort` | ⚠️ 见 §6.4 |

> 造数脚本与验证过程已固化，可重跑：`sql/verify_index.sh`（本文件 §12.3）。

### 6.3 为什么搜索不做全文索引（明确的取舍）

`LIKE '%kw%'` 无法用 B+Tree。三条路都评估过：

| 方案 | 结论 |
| --- | --- |
| 加 `FULLTEXT ... WITH PARSER ngram` | ❌ 不采用。ngram 默认 2 字切词，对「iPad」「F901」这类型号召回差；且写入多一套倒排维护，与「6000 行小表」的收益完全不成比例 |
| 上 ES | ❌ 单机 3.5 G 内存放不下第二个 JVM，且运维成本远超收益 |
| 保持 `LIKE` + **强制带上 `school_id + status` 前缀** | ✅ 采用。实测本校在售只有 245 行，扫完 0.1 ms 级；学校隔离天然把扫描量压到千行以内 |

**验收口径**：单校在售 > 5000 件时重评（届时先看 `slow_query_log` 里该 SQL 的 `Rows_examined`）。

### 6.4 深分页：前端必须用游标，不用 OFFSET

实测 `LIMIT 10 OFFSET 4000` 需要扫 4010 行再排序（2.4 ms，随页数线性变差）。列表接口统一改为游标：

```sql
-- 首页第二页起：带上上一页最后一条的 (rank_time, id)
SELECT id, title, price, cover_url
FROM ct_product
WHERE school_id = ? AND status = 0
  AND (rank_time, id) < (?, ?)
ORDER BY rank_time DESC, id DESC
LIMIT 20;
```

小程序是无限上滑，本来就不需要跳页，游标写法零成本。

---

## 7. 下沉到数据库的三条硬约束（已实测）

把最容易出错的三件事交给 MySQL，而不是靠代码自觉：

| 约束 | 实现 | 实测结果 |
| --- | --- | --- |
| 金额恒等 `total = fee + settle` | `CHECK chk_order_amount` | 插入 `100.00 + 2.00 = 99.00` → `ERROR 3819 Check constraint 'chk_order_amount' is violated` ✅ |
| 一商品一有效订单 | 生成列 `active_flag` + `UNIQUE(product_id, active_flag)` | 第二笔有效订单 → `ERROR 1062 Duplicate entry '1-1'`；**取消后 `active_flag` 变 NULL，允许重新下单** ✅ |
| 一订单一笔处理中退款 | 生成列 `active_flag` + `UNIQUE(order_id, active_flag)` | 第二笔处理中退款 → `ERROR 1062` ✅ |
| 售价 > 0 / 预算不倒挂 | `CHECK` | 均正确拒绝 ✅ |
| 手机号不重复注册 | `UNIQUE(phone_hash)` | 重复 → `ERROR 1062` ✅ |

**这一层直接改变了应用代码的写法**：下单不必再「先 SELECT 查有没有有效订单，再 INSERT」（有竞态），直接 INSERT，捕获 `1062` 翻译成「商品已被他人下单」即可。

---

## 8. 与 PRD 的三处偏差（有理由，需你知晓）

### 8.1 新增 `ct_order_proof`：交付凭证不放在商品图里

PRD §10.1 写的是 `ct_product_image.type(NORMAL/DELIVER)` 复用。**这是错的**：同一件商品可能经历「下单 → 取消 → 再下单」，交付凭证属于**某一次交易**，挂在商品上会出现「第二次交易的买家和第一次的凭证混在一起」。

改为独立表 `ct_order_proof(order_id, url, sort)`，商品图只管商品。表数量 +1，换掉一个必然发生的错乱。

### 8.2 新增 `ct_product.rank_time`：分享加权用一个可索引的列实现

PRD 说「24h 内排序分 +N」。若写成 `ORDER BY (boost_until > NOW()) DESC, create_time DESC`，这个表达式**没法走索引**，必然 filesort。

改为维护一个 `rank_time`：

```text
初始：rank_time = create_time
分享：rank_time = LEAST(create_time + 48h, GREATEST(rank_time, NOW() + 24h))
```

效果等价于「往前挪 24 小时」，且 `ORDER BY rank_time DESC` 直接吃 `idx_school_status_rank`。上限 48h 防止长期霸榜（BR-14 说「不承诺具体位置」，语义完全兼容）。

### 8.3 新增 `ct_wx_quota`：一次性订阅额度必须落库

微信订阅消息是「授权一次 = 可推一条」，额度按模板计。没有这张表就无法实现「剩余 2 次」的 UI 提示，也无法在额度为 0 时**主动跳过**而不是调用失败。

`(user_id, template_key)` 唯一，`remain_cnt` 每次授权 +1、每次推送 -1。

---

## 9. 事务、并发与幂等口径（写代码时照此执行）

| 场景 | 写法 | 理由 |
| --- | --- | --- |
| 下单锁商品 | `UPDATE ct_product SET status=2 WHERE id=? AND status=0` → 影响行数 0 则失败 | 用状态 CAS，不用 `SELECT ... FOR UPDATE` 后再判断 |
| 订单状态流转 | `UPDATE ct_order SET trade_status=? WHERE id=? AND trade_status=?` | 影响行数 0 = 并发冲突，返回「状态已变更」而不是静默成功 |
| 支付回调 | `INSERT INTO ct_payment(...) ON DUPLICATE KEY` + 订单 CAS | `out_trade_no` 唯一键挡住重复回调；两路（回调 + 主动查单）幂等 |
| 结算转账 | 以 `out_bill_no` 唯一键兜底 | 即使任务重复执行，也只会产生一张转账单 |
| 定时任务扫描 | 单条 `UPDATE ... WHERE id IN (SELECT ... LIMIT 100)` 或逐条 CAS | 必须限量，否则一次扫全表会长时间持锁 |
| 锁顺序 | 商品 → 订单 → 结算 → 退款 | 固定顺序防死锁（业务上天然如此，别反过来写） |

> **绝对禁止**：在超时关单的条件里叠加商品状态（如 `AND p.status='2'`）。这是原项目踩过的坑 —— 商品状态会被上下架/后台改写，加上就永久漏扫，订单卡在「待支付」几十天。

---

## 10. 时区、字符集与连接参数

```yaml
# docker-compose（部署时生效，需重启 mysql 容器）
command:
  - --default-time-zone=+08:00
  - --character-set-server=utf8mb4
  - --collation-server=utf8mb4_0900_ai_ci
  - --innodb-buffer-pool-size=128M
  - --max-connections=151
  - --slow-query-log=1
  - --long-query-time=1
```

JVM 侧：`-Duser.timezone=Asia/Shanghai`；JDBC URL 加 `serverTimezone=Asia/Shanghai&characterEncoding=utf8mb4`。
**两侧必须一致**，否则 72 小时自动确认会整体偏 8 小时 —— 这类 bug 在测试环境（都跑本机）永远复现不出来。

> 当前容器是 `SYSTEM=CST`，恰好正确；但 `SYSTEM` 依赖宿主环境，镜像升级或换机就会漂。`--default-time-zone` 是显式钉死，不加这一条等于埋雷。

---

## 11. 备份、归档与容量

| 项 | 方案 |
| --- | --- |
| 每日备份 | `mysqldump --single-transaction --routines campus_market > dump.sql` 后 `gzip`，保留 14 天，落 `/opt/campus-market/backup/` |
| 备份校验 | 每日 `gzip -t` + 每周一次「恢复到临时库并 `CHECK TABLE`」 |
| 异地 | 每周拉回本地一份（当前已开始执行） |
| 归档 | `ct_message` / `ct_alert_log` / `ct_ai_log` 超 180 天按月归档到 `*_history` 表后删除主表数据 |
| 监控 | `slow_query_log`（>1s）+ 表行数周报；`Rows_examined / Rows_sent > 100` 视为待优化 |

---

## 12. 可重复执行的验证

### 12.1 建表与初始化

```bash
ssh root@101.37.78.97
cd /opt/campus-market/sql
docker exec -i -e MYSQL_PWD='<MK_DB_PASSWORD>' mk-mysql mysql --default-character-set=utf8mb4 -umk campus_market < schema.sql
docker exec -i -e MYSQL_PWD='<MK_DB_PASSWORD>' mk-mysql mysql --default-character-set=utf8mb4 -umk campus_market < data.sql
```

### 12.2 结构与数据自检

```sql
SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='campus_market';      -- 23
-- 注意：statistics 每个「索引列」一行 → COUNT(*) 得 146，是列数不是索引数
-- 也不能用 COUNT(DISTINCT index_name)：同名索引在不同表会被合并（得 56，错的）
SELECT COUNT(DISTINCT CONCAT(table_name, index_name)) FROM information_schema.statistics WHERE table_schema='campus_market';  -- 84
SELECT COUNT(*) FROM information_schema.check_constraints WHERE constraint_schema='campus_market'; -- 7
SELECT COUNT(*) FROM ct_school;   -- 1365
SELECT COUNT(*) FROM ct_config;   -- 42
SELECT COUNT(*) FROM ct_role;     -- 4
```

### 12.3 索引验证（可重跑）

`sql/verify_index.sh`：建临时库 `mk_perf` → 造 6000/5000/3000/20000 行 → 打印 12 条关键 SQL 的 `EXPLAIN` 与 `EXPLAIN ANALYZE` → **自动 drop 临时库**。
要求：任何一条出现 `type=ALL`（除搜索外）或「大结果集 + Using filesort」，视为索引失效。

### 12.4 约束验证（可重跑）

`sql/verify_constraint.sql`：7 条「应当报错」的插入 + 1 条「应当成功」的取消后重下单，全部以 `--force` 执行并打印错误码。

---

## 13. 决策记录（v1.1 全部定稿）

| # | 事项 | 结论 | 影响 |
| --- | --- | --- | --- |
| Q1 | 手机号存储方式 | **已按 B 实现**：AES-256-GCM 密文 + SHA-256(phone+pepper) 索引 | 需要 `MK_PHONE_PEPPER` 与加解密工具类 |
| Q2 | 学籍核验 | **不做**，`ct_user` 无学籍字段 | 「本校」是自选而非已核验，文案不得宣称「已认证」 |
| Q3 | 求购是否开放直接联系 | **开放**（`contact_*` 已建），每日查看上限 10 次 | 接口层限流，键 `mk.wanted.contact.daily.limit` |
| Q4 | 买家侧是否隐藏服务费 | **改为后台可配**：`mk.fee.buyer.visible`，当前 `0`（隐藏）。开启时买家只看到「平台服务费 ¥X（由卖家承担）」，`settle_amount` 对买家恒不返回 | 纯展示，不影响表结构（键已入 `ct_config`） |
| Q5 | 是否接虚拟号（隐私号） | **不接** | 若要接，`contact_phone_*` 旁加 `virtual_no` 即可，不需改主结构 |
| Q6 | 图片上限定 5 MB | **已按 5 MB 写入** `ct_config` | 与原项目 10 MB 不同 |
| Q7 | 提醒开关 / 协议同意的存储位置 | **落库 `ct_user`**（`alert_enabled` / `agreement_version` / `agreement_time`），不用 Redis | 见 §5.6；迁移脚本已备 |

---

## 14. 上线 DDL 铁律（成本最高的一条经验）

1. **`sql/` 里有文件 ≠ 生产已执行**。每次发版必须跑一遍「表结构体检」：
   ```sql
   -- mapper 里引用的表 vs 生产实际表，差集必须为空
   SELECT table_name FROM information_schema.tables WHERE table_schema='campus_market';
   ```
2. **DDL 与代码同批发布**，不允许「先发代码，回头补表」。
3. 所有变更脚本进 `sql/migrate/` 并**幂等**（`IF NOT EXISTS` / `ADD COLUMN IF NOT EXISTS` 不支持时用存储过程判 `information_schema`，见 `20261025_v1.1_*.sql`）。
4. 变更前必备份；`ALTER` 大表用 `ALGORITHM=INPLACE, LOCK=NONE` 并先在临时库试跑。
5. **`config_key` 类字典表必须有唯一索引** —— 原项目就因为没有唯一键，参数页重复「新增」产生了重复行，直读 `limit 1` 取到旧值，导致费率长期不生效。

---

**文档结束 · v1.1 · 已在服务器执行（23 表 / 84 索引对象 / 7 约束 / 42 条参数 / `ct_user` +3 列）**

增量脚本：`sql/migrate/20261025_v1.1_fee_visible_user_flags.sql`（幂等）。新建库跑 `schema.sql` + `data.sql` 即含全部变更，**无需**再跑 migrate。
