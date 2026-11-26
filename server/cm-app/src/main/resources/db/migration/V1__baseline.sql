-- =====================================================================
-- Flyway V1：基线建表 + 初始数据
--
-- ⚠️ 本文件由 sql/gen_flyway_baseline.py 生成，**不要手改**。
--    改表结构请改 sql/schema.sql（或新增 sql/migrate/V2__xxx.sql），
--    然后重新运行生成脚本。
--
-- 执行策略：
--   · 空库（本地/新环境）：Flyway 执行本文件，建 23 表 + 初始数据
--   · 已有库（生产，23 表已存在）：baseline-on-migrate + baseline-version=1
--     → 只写一条 baseline 记录，跳过本文件，之后从 V2 开始增量
--
-- 源文件校验和（sha256，前 16 位）：
--   schema.sql 8291b51597b8f304
--   data.sql   9e476c98b62f2730
-- =====================================================================

-- =====================================================================
-- campus-market 校园集市 · 全量建表脚本  v1.0
-- 目标库：campus_market    数据库：MySQL 8.0.27
-- 字符集：utf8mb4 / utf8mb4_0900_ai_ci（8.0 原生，忽略大小写与重音）
-- 金额：DECIMAL(10,2)，禁止浮点；时间：DATETIME（字面量存储，不随时区跳变）
-- 幂等：全部 CREATE TABLE IF NOT EXISTS，可重复执行
-- 分片：单文件按「基础域 / 商品域 / 交易域 / 触达域 / 后台域」顺序建表，无跨域外键
-- =====================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ---------------------------------------------------------------------
-- 1. 基础域
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_school` (
  `id`          INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name`        VARCHAR(64)  NOT NULL                COMMENT '学校全称',
  `short_name`  VARCHAR(32)  NOT NULL DEFAULT ''     COMMENT '简称，如「北大」',
  `province`    VARCHAR(32)  NOT NULL                COMMENT '省份',
  `city`        VARCHAR(32)  NOT NULL DEFAULT ''     COMMENT '城市',
  `pinyin`      VARCHAR(64)  NOT NULL DEFAULT ''     COMMENT '拼音首字母串，用于字母索引与搜索',
  `sort`        INT          NOT NULL DEFAULT 0      COMMENT '排序值，越小越前',
  `is_hot`      TINYINT      NOT NULL DEFAULT 0      COMMENT '是否热门推荐 0否 1是',
  `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '0正常 1停用（停用后不可选、不可下单）',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_province_sort` (`province`, `sort`),
  KEY `idx_pinyin` (`pinyin`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学校（隔离根）';

CREATE TABLE IF NOT EXISTS `ct_category` (
  `id`          INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `parent_id`   INT UNSIGNED NOT NULL DEFAULT 0      COMMENT '父级 ID，0 表示一级分类（本期只做一级）',
  `name`        VARCHAR(32)  NOT NULL                COMMENT '分类名',
  `icon`        VARCHAR(255) NOT NULL DEFAULT ''     COMMENT '图标标识或 URL',
  `sort`        INT          NOT NULL DEFAULT 0      COMMENT '排序值',
  `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '0启用 1停用',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_parent_name` (`parent_id`, `name`),
  KEY `idx_parent_sort` (`parent_id`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品分类';

CREATE TABLE IF NOT EXISTS `ct_user` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `openid`          VARCHAR(64)  NOT NULL                COMMENT '微信 openid，一 openid 一用户',
  `unionid`         VARCHAR(64)  NULL DEFAULT NULL       COMMENT '微信 unionid，可空',
  `nickname`        VARCHAR(64)  NOT NULL DEFAULT ''     COMMENT '昵称',
  `avatar`          VARCHAR(255) NOT NULL DEFAULT ''     COMMENT '头像 URL',
  `school_id`       INT UNSIGNED NULL DEFAULT NULL       COMMENT '当前学校，未选校为 NULL',
  `phone_cipher`    VARBINARY(255) NULL DEFAULT NULL     COMMENT '手机号密文（AES-256-GCM：12B IV + 密文 + 16B Tag）',
  `phone_hash`      CHAR(64)     NULL DEFAULT NULL       COMMENT '手机号 SHA-256(phone+pepper)，用于查重与登录匹配',
  `phone_tail`      CHAR(4)      NULL DEFAULT NULL       COMMENT '手机号后 4 位，列表脱敏展示用，避免解密',
  `status`          TINYINT      NOT NULL DEFAULT 0      COMMENT '0正常 1封禁 2已注销',
  `alert_enabled`   TINYINT      NOT NULL DEFAULT 1      COMMENT '提醒总开关 1开 0关；只影响订阅类提醒，订单类系统消息不受影响',
  `agreement_version` VARCHAR(16) NOT NULL DEFAULT ''    COMMENT '已同意的协议版本，空=未同意；与 ct_config mk.site.agreement.version 比对',
  `agreement_time`  DATETIME     NULL DEFAULT NULL       COMMENT '最近一次同意协议时间（合规留痕，争议时举证）',
  `last_login_time` DATETIME     NULL DEFAULT NULL       COMMENT '最近登录时间',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_openid` (`openid`),
  UNIQUE KEY `uk_phone_hash` (`phone_hash`),
  KEY `idx_school` (`school_id`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户';

-- ---------------------------------------------------------------------
-- 2. 商品域
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_product` (
  `id`                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `school_id`            INT UNSIGNED    NOT NULL                COMMENT '归属学校，创建后不可改（BR-07）',
  `seller_id`            BIGINT UNSIGNED NOT NULL                COMMENT '卖家用户 ID',
  `category_id`          INT UNSIGNED    NOT NULL                COMMENT '一级分类 ID',
  `title`                VARCHAR(60)     NOT NULL                COMMENT '标题，业务限 2-40 字',
  `description`          VARCHAR(1200)   NOT NULL DEFAULT ''     COMMENT '描述，业务限 10-1000 字',
  `price`                DECIMAL(10,2)   NOT NULL                COMMENT '售价（标价，即买家实付，BR-01）',
  `orig_price`           DECIMAL(10,2)   NULL DEFAULT NULL       COMMENT '购入价，仅 > price 时展示「购入价」参考',
  `cond_level`           TINYINT         NOT NULL DEFAULT 2      COMMENT '成色 1全新 2几乎全新 3轻微使用 4明显使用',
  `cover_url`            VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '封面图 URL（= sort 最小的图片）',
  `image_count`          TINYINT         NOT NULL DEFAULT 0      COMMENT '图片数量 1-9',
  `delivery_type`        TINYINT         NOT NULL DEFAULT 0      COMMENT '交付方式 0面交 1校内自提点',
  `meet_place`           VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '约见/自提地点',
  `contact_phone_cipher` VARBINARY(255)  NULL DEFAULT NULL       COMMENT '联系手机号密文',
  `contact_phone_tail`   CHAR(4)         NULL DEFAULT NULL       COMMENT '联系手机号后 4 位',
  `contact_wechat`       VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '微信号',
  `contact_qq`           VARCHAR(24)     NOT NULL DEFAULT ''     COMMENT 'QQ 号',
  `status`               TINYINT         NOT NULL DEFAULT 0      COMMENT '0在售 1已下架 2交易中 3已售出 4违规下架 5已删除',
  `status_reason`        VARCHAR(200)    NOT NULL DEFAULT ''     COMMENT '违规下架/驳回原因',
  `view_count`           INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '浏览量（异步累加）',
  `favorite_count`       INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '收藏数',
  `rank_time`            DATETIME        NOT NULL                COMMENT '排序时间 = 发布时间 + 分享加权（上限 +48h），首页按此倒序',
  `onsale_time`          DATETIME        NULL DEFAULT NULL       COMMENT '最近一次上架时间',
  `sold_time`            DATETIME        NULL DEFAULT NULL       COMMENT '售出时间（价格参考按此取近 90 天）',
  `create_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_school_status_rank` (`school_id`, `status`, `rank_time`),
  KEY `idx_school_cat_status_rank` (`school_id`, `category_id`, `status`, `rank_time`),
  KEY `idx_seller_status` (`seller_id`, `status`, `create_time`),
  KEY `idx_school_sold` (`school_id`, `category_id`, `status`, `sold_time`),
  CONSTRAINT `chk_product_price` CHECK (`price` > 0),
  CONSTRAINT `chk_product_orig` CHECK (`orig_price` IS NULL OR `orig_price` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品';

CREATE TABLE IF NOT EXISTS `ct_product_image` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id`  BIGINT UNSIGNED NOT NULL                COMMENT '商品 ID',
  `url`         VARCHAR(255)    NOT NULL                COMMENT '图片 URL（相对路径 /mk/upload/...）',
  `thumb_url`   VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '缩略图 URL',
  `sort`        TINYINT         NOT NULL DEFAULT 0      COMMENT '顺序，0 为封面',
  `width`       SMALLINT UNSIGNED NULL DEFAULT NULL     COMMENT '宽（px）',
  `height`      SMALLINT UNSIGNED NULL DEFAULT NULL     COMMENT '高（px）',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_product_sort` (`product_id`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品图片';

-- ---------------------------------------------------------------------
-- 3. 交易域
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_order` (
  `id`                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_no`             VARCHAR(32)     NOT NULL                COMMENT '业务单号 CM+yyyyMMddHHmmss+3位随机',
  `school_id`            INT UNSIGNED    NOT NULL                COMMENT '冗余学校，避免列表 join 商品表',
  `product_id`           BIGINT UNSIGNED NOT NULL                COMMENT '商品 ID',
  `buyer_id`             BIGINT UNSIGNED NOT NULL                COMMENT '买家 ID',
  `seller_id`            BIGINT UNSIGNED NOT NULL                COMMENT '卖家 ID',
  `product_title`        VARCHAR(60)     NOT NULL                COMMENT '商品标题快照，防后续信息变化',
  `product_cover`        VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT '商品封面快照',
  `total_amount`         DECIMAL(10,2)   NOT NULL                COMMENT '成交价（= 买家实付，锁价）',
  `platform_fee`         DECIMAL(10,2)   NOT NULL                COMMENT '平台服务费（向卖家收，锁价）',
  `settle_amount`        DECIMAL(10,2)   NOT NULL                COMMENT '应结给卖家 = total_amount - platform_fee',
  `fee_rate`             DECIMAL(5,4)    NOT NULL DEFAULT 0      COMMENT '锁价时的费率快照，便于对账追溯',
  `trade_status`         TINYINT         NOT NULL DEFAULT 0      COMMENT '0待支付 1待交付 2待确认 3已完成 4已取消 5退款中 6已退款',
  `pay_status`           TINYINT         NOT NULL DEFAULT 0      COMMENT '0未支付 1已支付 2已退款',
  `active_flag`          TINYINT GENERATED ALWAYS AS (CASE WHEN `trade_status` IN (0,1,2,5) THEN 1 ELSE NULL END) STORED COMMENT '有效占位标记：DB 层保证一商品仅一个有效订单（BR-08）',
  `contact_name`         VARCHAR(20)     NOT NULL DEFAULT ''     COMMENT '联系人',
  `contact_phone_cipher` VARBINARY(255)  NULL DEFAULT NULL       COMMENT '联系手机号密文（下单时快照）',
  `contact_phone_tail`   CHAR(4)         NULL DEFAULT NULL       COMMENT '联系手机号后 4 位',
  `delivery_type`        TINYINT         NOT NULL DEFAULT 0      COMMENT '0面交 1校内自提点',
  `meet_place`           VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '约见地点',
  `remark`               VARCHAR(120)    NOT NULL DEFAULT ''     COMMENT '买家备注，业务限 100 字',
  `pay_expire_time`      DATETIME        NOT NULL                COMMENT '支付截止时间（下单 +30min）',
  `pay_time`             DATETIME        NULL DEFAULT NULL       COMMENT '支付成功时间',
  `deliver_time`         DATETIME        NULL DEFAULT NULL       COMMENT '卖家提交凭证时间',
  `auto_confirm_time`    DATETIME        NULL DEFAULT NULL       COMMENT '自动确认收货截止时间（凭证 +72h）',
  `finish_time`          DATETIME        NULL DEFAULT NULL       COMMENT '完成时间',
  `cancel_time`          DATETIME        NULL DEFAULT NULL       COMMENT '取消/关闭时间',
  `cancel_reason`        VARCHAR(100)    NOT NULL DEFAULT ''     COMMENT '取消原因（超时未支付/买家取消）',
  `confirm_type`         TINYINT         NOT NULL DEFAULT 0      COMMENT '确认方式 0未确认 1买家手动 2系统自动',
  `create_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  UNIQUE KEY `uk_product_active` (`product_id`, `active_flag`),
  KEY `idx_buyer_status_time` (`buyer_id`, `trade_status`, `create_time`),
  KEY `idx_buyer_time` (`buyer_id`, `create_time`),
  KEY `idx_seller_status_time` (`seller_id`, `trade_status`, `create_time`),
  KEY `idx_seller_time` (`seller_id`, `create_time`),
  KEY `idx_pay_expire` (`trade_status`, `pay_expire_time`),
  KEY `idx_auto_confirm` (`trade_status`, `auto_confirm_time`),
  CONSTRAINT `chk_order_amount` CHECK (`total_amount` = `platform_fee` + `settle_amount`),
  CONSTRAINT `chk_order_nonneg` CHECK (`total_amount` > 0 AND `platform_fee` >= 0 AND `settle_amount` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单';

CREATE TABLE IF NOT EXISTS `ct_order_log` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`      BIGINT UNSIGNED NOT NULL                COMMENT '订单 ID',
  `from_status`   TINYINT         NOT NULL                COMMENT '原状态',
  `to_status`     TINYINT         NOT NULL                COMMENT '新状态',
  `operator_type` TINYINT         NOT NULL                COMMENT '1买家 2卖家 3系统 4管理员',
  `operator_id`   BIGINT UNSIGNED NULL DEFAULT NULL       COMMENT '操作人 ID，系统操作可为空',
  `remark`        VARCHAR(200)    NOT NULL DEFAULT ''     COMMENT '备注/原因',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_order` (`order_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单状态流转日志（FR-418）';

CREATE TABLE IF NOT EXISTS `ct_order_proof` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`    BIGINT UNSIGNED NOT NULL                COMMENT '订单 ID',
  `url`         VARCHAR(255)    NOT NULL                COMMENT '凭证图 URL',
  `sort`        TINYINT         NOT NULL DEFAULT 0      COMMENT '顺序',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_order_sort` (`order_id`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='交付凭证图（1-3 张，属订单而非商品）';

CREATE TABLE IF NOT EXISTS `ct_payment` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`       BIGINT UNSIGNED NOT NULL                COMMENT '订单 ID',
  `out_trade_no`   VARCHAR(32)     NOT NULL                COMMENT '商户订单号（= order_no，微信幂等键）',
  `transaction_id` VARCHAR(64)     NULL DEFAULT NULL       COMMENT '微信支付订单号，回调/查单后写入',
  `prepay_id`      VARCHAR(64)     NULL DEFAULT NULL       COMMENT '预支付 ID，重复发起支付会刷新',
  `amount`         DECIMAL(10,2)   NOT NULL                COMMENT '支付金额（元），调用微信时 ×100 转分',
  `status`         TINYINT         NOT NULL DEFAULT 0      COMMENT '0待支付 1成功 2失败 3已关闭',
  `pay_type`       VARCHAR(16)     NOT NULL DEFAULT 'JSAPI' COMMENT '支付方式',
  `raw_notify`     TEXT            NULL                    COMMENT '回调原始报文，举证与排障用',
  `notify_time`    DATETIME        NULL DEFAULT NULL       COMMENT '回调到达时间',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_out_trade_no` (`out_trade_no`),
  UNIQUE KEY `uk_transaction_id` (`transaction_id`),
  KEY `idx_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付记录（回调原文留存）';

CREATE TABLE IF NOT EXISTS `ct_refund` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `refund_no`       VARCHAR(32)     NOT NULL                COMMENT '退款单号（微信幂等键）',
  `order_id`        BIGINT UNSIGNED NOT NULL                COMMENT '订单 ID',
  `buyer_id`        BIGINT UNSIGNED NOT NULL                COMMENT '买家 ID',
  `seller_id`       BIGINT UNSIGNED NOT NULL                COMMENT '卖家 ID',
  `amount`          DECIMAL(10,2)   NOT NULL                COMMENT '退款金额（全额，= 订单成交价）',
  `reason_type`     TINYINT         NOT NULL                COMMENT '1卖家未交付 2与描述不符 3商品损坏 4其他',
  `reason`          VARCHAR(300)    NOT NULL                COMMENT '退款说明，≥5 字',
  `evidence`        JSON            NULL                    COMMENT '凭证图 URL 数组，最多 3 张',
  `status`          TINYINT         NOT NULL DEFAULT 0      COMMENT '0待卖家处理 1待仲裁 2退款中 3已退款 4已驳回 5已撤回',
  `active_flag`     TINYINT GENERATED ALWAYS AS (CASE WHEN `status` IN (0,1,2) THEN 1 ELSE NULL END) STORED COMMENT '处理中占位：一订单同时仅 1 笔处理中退款',
  `reject_reason`   VARCHAR(300)    NOT NULL DEFAULT ''     COMMENT '卖家拒绝理由',
  `arbitrate_by`    BIGINT UNSIGNED NULL DEFAULT NULL       COMMENT '仲裁管理员 ID',
  `arbitrate_remark` VARCHAR(300)   NOT NULL DEFAULT ''     COMMENT '仲裁判定理由',
  `arbitrate_time`  DATETIME        NULL DEFAULT NULL       COMMENT '仲裁时间',
  `wx_refund_id`    VARCHAR(64)     NULL DEFAULT NULL       COMMENT '微信退款单号',
  `refund_time`     DATETIME        NULL DEFAULT NULL       COMMENT '退款到账时间',
  `expire_time`     DATETIME        NOT NULL                COMMENT '卖家处理截止（48h 后自动同意）',
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_no` (`refund_no`),
  UNIQUE KEY `uk_order_active` (`order_id`, `active_flag`),
  KEY `idx_status_expire` (`status`, `expire_time`),
  KEY `idx_buyer_time` (`buyer_id`, `create_time`),
  CONSTRAINT `chk_refund_amount` CHECK (`amount` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='退款单（仅全额退款）';

CREATE TABLE IF NOT EXISTS `ct_settlement` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_id`         BIGINT UNSIGNED NOT NULL                COMMENT '订单 ID（唯一，一单一结算）',
  `seller_id`        BIGINT UNSIGNED NOT NULL                COMMENT '卖家 ID',
  `total_amount`     DECIMAL(10,2)   NOT NULL                COMMENT '成交价快照',
  `platform_fee`     DECIMAL(10,2)   NOT NULL                COMMENT '服务费快照',
  `amount`           DECIMAL(10,2)   NOT NULL                COMMENT '实付给卖家金额（= total - fee，≥0.10）',
  `status`           TINYINT         NOT NULL DEFAULT 0      COMMENT '0待转账 1转账中 2待卖家确认 3已到账 4失败重试 5转人工 6已过期',
  `out_bill_no`      VARCHAR(32)     NOT NULL                COMMENT '商户转账单号（微信幂等键，唯一）',
  `transfer_bill_no` VARCHAR(64)     NULL DEFAULT NULL       COMMENT '微信转账单号',
  `package_info`     VARCHAR(512)    NULL DEFAULT NULL       COMMENT '商家转账 package 信息，供卖家确认收款',
  `retry_count`      TINYINT         NOT NULL DEFAULT 0      COMMENT '已重试次数（≤3）',
  `next_retry_time`  DATETIME        NULL DEFAULT NULL       COMMENT '下次重试时间（10min/1h/6h）',
  `fail_reason`      VARCHAR(300)    NOT NULL DEFAULT ''     COMMENT '失败原因',
  `request_time`     DATETIME        NULL DEFAULT NULL       COMMENT '最近一次调用转账时间',
  `arrive_time`      DATETIME        NULL DEFAULT NULL       COMMENT '到账时间',
  `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order` (`order_id`),
  UNIQUE KEY `uk_out_bill_no` (`out_bill_no`),
  KEY `idx_status_retry` (`status`, `next_retry_time`),
  KEY `idx_seller_status_time` (`seller_id`, `status`, `create_time`),
  CONSTRAINT `chk_settle_amount` CHECK (`amount` >= 0 AND `amount` = `total_amount` - `platform_fee`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算单（转账）';

-- ---------------------------------------------------------------------
-- 4. 触达域（消息 / 收藏 / 求购 / 订阅 / 提醒 / 分享 / AI）
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_message` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '接收人 ID',
  `type`        TINYINT         NOT NULL DEFAULT 1      COMMENT '1交易 2系统 3提醒',
  `title`       VARCHAR(80)     NOT NULL                COMMENT '标题',
  `content`     VARCHAR(500)    NOT NULL                COMMENT '正文',
  `biz_type`    VARCHAR(20)     NOT NULL DEFAULT ''     COMMENT '业务类型 ORDER/PRODUCT/WANTED/SETTLE/REFUND',
  `biz_id`      BIGINT UNSIGNED NULL DEFAULT NULL       COMMENT '业务主键，点击跳转用',
  `is_read`     TINYINT         NOT NULL DEFAULT 0      COMMENT '0未读 1已读',
  `read_time`   DATETIME        NULL DEFAULT NULL       COMMENT '阅读时间',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_read_time` (`user_id`, `is_read`, `create_time`),
  KEY `idx_user_type_time` (`user_id`, `type`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='站内消息';

CREATE TABLE IF NOT EXISTS `ct_favorite` (
  `id`                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`             BIGINT UNSIGNED NOT NULL                COMMENT '用户 ID',
  `product_id`          BIGINT UNSIGNED NOT NULL                COMMENT '商品 ID',
  `price_on_favorite`   DECIMAL(10,2)   NOT NULL                COMMENT '收藏时价格，展示「收藏时 ¥X」',
  `alert_base_price`    DECIMAL(10,2)   NULL DEFAULT NULL       COMMENT '上次提醒时的价格，用于 7 天去重',
  `last_alert_time`     DATETIME        NULL DEFAULT NULL       COMMENT '上次降价提醒时间',
  `create_time`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_product` (`user_id`, `product_id`),
  KEY `idx_product` (`product_id`),
  KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='收藏（同时是降价订阅）';

CREATE TABLE IF NOT EXISTS `ct_wanted` (
  `id`                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `school_id`            INT UNSIGNED    NOT NULL                COMMENT '归属学校，创建后不可改（BR-12）',
  `user_id`              BIGINT UNSIGNED NOT NULL                COMMENT '发布人 ID',
  `category_id`          INT UNSIGNED    NOT NULL                COMMENT '分类 ID',
  `title`                VARCHAR(60)     NOT NULL                COMMENT '想要什么，业务限 2-40 字',
  `budget_min`           DECIMAL(10,2)   NULL DEFAULT NULL       COMMENT '预算下限，可空',
  `budget_max`           DECIMAL(10,2)   NOT NULL                COMMENT '预算上限，必填',
  `cond_level`           TINYINT         NULL DEFAULT NULL       COMMENT '成色要求，空表示不限',
  `delivery_type`        TINYINT         NOT NULL DEFAULT 0      COMMENT '0面交 1自提点',
  `description`          VARCHAR(300)    NOT NULL DEFAULT ''     COMMENT '补充说明，限 200 字',
  `contact_phone_cipher` VARBINARY(255)  NULL DEFAULT NULL       COMMENT '联系手机号密文',
  `contact_phone_tail`   CHAR(4)         NULL DEFAULT NULL       COMMENT '联系手机号后 4 位',
  `contact_wechat`       VARCHAR(64)     NOT NULL DEFAULT ''     COMMENT '微信号',
  `contact_qq`           VARCHAR(24)     NOT NULL DEFAULT ''     COMMENT 'QQ 号',
  `status`               TINYINT         NOT NULL DEFAULT 0      COMMENT '0有效 1已解决 2已过期 3已关闭 4违规下架',
  `expire_time`          DATETIME        NOT NULL                COMMENT '过期时间（发布 +15 天）',
  `view_count`           INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '浏览数',
  `contact_count`        INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '联系方式被查看次数',
  `resolve_time`         DATETIME        NULL DEFAULT NULL       COMMENT '标记已解决时间',
  `close_reason`         VARCHAR(100)    NOT NULL DEFAULT ''     COMMENT '关闭/下架原因',
  `create_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_school_status_time` (`school_id`, `status`, `create_time`),
  KEY `idx_school_cat_status` (`school_id`, `category_id`, `status`, `create_time`),
  KEY `idx_user_status` (`user_id`, `status`),
  KEY `idx_status_expire` (`status`, `expire_time`),
  CONSTRAINT `chk_wanted_budget` CHECK (`budget_max` > 0 AND (`budget_min` IS NULL OR `budget_max` >= `budget_min`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='求购（第二类供给，无订单无资金）';

CREATE TABLE IF NOT EXISTS `ct_subscription` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '用户 ID',
  `type`        TINYINT         NOT NULL                COMMENT '1关键词 2分类 3收藏降价 4求购命中',
  `target_id`   BIGINT UNSIGNED NULL DEFAULT NULL       COMMENT '分类 ID 或求购 ID；关键词为空',
  `keyword`     VARCHAR(24)     NULL DEFAULT NULL       COMMENT '关键词，2-20 字',
  `school_id`   INT UNSIGNED    NOT NULL                COMMENT '所属学校，隔离匹配用',
  `enabled`     TINYINT         NOT NULL DEFAULT 1      COMMENT '0关闭 1开启',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_type_target` (`user_id`, `type`, `target_id`),
  KEY `idx_school_type_target` (`school_id`, `type`, `target_id`, `enabled`),
  KEY `idx_user_type` (`user_id`, `type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='提醒订阅';

CREATE TABLE IF NOT EXISTS `ct_alert_log` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '接收人 ID',
  `biz_type`    TINYINT         NOT NULL                COMMENT '1上新 2降价 3求购命中',
  `biz_id`      BIGINT UNSIGNED NOT NULL                COMMENT '触发对象 ID（商品/求购）',
  `channel`     TINYINT         NOT NULL DEFAULT 1      COMMENT '1站内 2微信订阅消息',
  `result`      TINYINT         NOT NULL DEFAULT 1      COMMENT '1成功 2失败 3被频控跳过 4免打扰顺延',
  `send_date`   DATE            NOT NULL                COMMENT '发送日期，按日计数用',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_biz_time` (`user_id`, `biz_type`, `biz_id`, `create_time`),
  KEY `idx_user_date_channel` (`user_id`, `send_date`, `channel`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='提醒发送记录（频控与去重依据）';

CREATE TABLE IF NOT EXISTS `ct_wx_quota` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`       BIGINT UNSIGNED NOT NULL                COMMENT '用户 ID',
  `template_key`  VARCHAR(32)     NOT NULL                COMMENT '模板标识 PAY_SUCCESS/TO_CONFIRM/REFUND_RESULT/SETTLE_ARRIVE',
  `remain_cnt`    SMALLINT        NOT NULL DEFAULT 0      COMMENT '剩余可推送次数（一次性订阅，用户每授权一次 +1）',
  `last_auth_time` DATETIME       NULL DEFAULT NULL       COMMENT '最近一次授权时间',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_template` (`user_id`, `template_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='微信一次性订阅消息额度';

CREATE TABLE IF NOT EXISTS `ct_product_share` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id`  BIGINT UNSIGNED NOT NULL                COMMENT '商品 ID',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '分享人 ID',
  `channel`     VARCHAR(16)     NOT NULL DEFAULT ''     COMMENT 'FRIEND/TIMELINE/COPY_LINK',
  `boost_until` DATETIME        NULL DEFAULT NULL       COMMENT '本次加权截止时间',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_product_time` (`product_id`, `create_time`),
  KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分享记录（曝光加权依据）';

CREATE TABLE IF NOT EXISTS `ct_ai_log` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '用户 ID',
  `scene`       TINYINT         NOT NULL DEFAULT 1      COMMENT '1图生文 2价格参考',
  `model`       VARCHAR(48)     NOT NULL DEFAULT ''     COMMENT '模型标识',
  `cost_ms`     INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
  `success`     TINYINT         NOT NULL DEFAULT 1      COMMENT '1成功 0失败',
  `fallback`    TINYINT         NOT NULL DEFAULT 0      COMMENT '1发生降级（规则模板兜底）',
  `fail_reason` VARCHAR(200)    NOT NULL DEFAULT ''     COMMENT '失败原因',
  `send_date`   DATE            NOT NULL                COMMENT '调用日期，按日限额统计',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_date` (`user_id`, `send_date`),
  KEY `idx_scene_date` (`scene`, `send_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 调用日志（成本与失败率）';

-- ---------------------------------------------------------------------
-- 5. 后台域
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_role` (
  `id`          INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `code`        VARCHAR(32)  NOT NULL                COMMENT '角色编码 SUPER_ADMIN/SCHOOL_ADMIN/CS/FINANCE',
  `name`        VARCHAR(32)  NOT NULL                COMMENT '角色名',
  `perm_json`   JSON         NULL                    COMMENT '权限码数组',
  `status`      TINYINT      NOT NULL DEFAULT 0      COMMENT '0启用 1停用',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='管理员角色';

CREATE TABLE IF NOT EXISTS `ct_admin` (
  `id`              INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`        VARCHAR(32)  NOT NULL                COMMENT '登录名',
  `password`        CHAR(60)     NOT NULL                COMMENT 'BCrypt 密文',
  `real_name`       VARCHAR(32)  NOT NULL DEFAULT ''     COMMENT '姓名',
  `role_id`         INT UNSIGNED NOT NULL                COMMENT '角色 ID',
  `school_id`       INT UNSIGNED NULL DEFAULT NULL       COMMENT '限定学校，NULL 表示全平台',
  `status`          TINYINT      NOT NULL DEFAULT 0      COMMENT '0启用 1停用',
  `last_login_time` DATETIME     NULL DEFAULT NULL       COMMENT '最近登录时间',
  `last_login_ip`   VARCHAR(45)  NULL DEFAULT NULL       COMMENT '最近登录 IP',
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_role` (`role_id`),
  KEY `idx_school` (`school_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台管理员';

CREATE TABLE IF NOT EXISTS `ct_config` (
  `id`           INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key`   VARCHAR(64)  NOT NULL                COMMENT '配置键，全局唯一',
  `config_value` VARCHAR(500) NOT NULL DEFAULT ''     COMMENT '配置值（统一字符串存储，按 value_type 解析）',
  `value_type`   VARCHAR(16)  NOT NULL DEFAULT 'STRING' COMMENT 'STRING/INT/DECIMAL/BOOL/JSON',
  `remark`       VARCHAR(200) NOT NULL DEFAULT ''     COMMENT '说明',
  `update_by`    VARCHAR(32)  NOT NULL DEFAULT ''     COMMENT '最后修改人',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统参数（键唯一，禁止重复行）';

-- ---------------------------------------------------------------------
-- 6. 后台操作日志（管理端关键动作留痕，FR-710）
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_admin_log` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `admin_id`    INT UNSIGNED    NOT NULL                COMMENT '管理员 ID',
  `action`      VARCHAR(32)     NOT NULL                COMMENT '审核/下架/仲裁/退款/改配置',
  `target_type` VARCHAR(20)     NOT NULL DEFAULT ''     COMMENT '对象类型',
  `target_id`   BIGINT UNSIGNED NULL DEFAULT NULL       COMMENT '对象 ID',
  `before_json` JSON            NULL                    COMMENT '变更前',
  `after_json`  JSON            NULL                    COMMENT '变更后',
  `ip`          VARCHAR(45)     NOT NULL DEFAULT ''     COMMENT '来源 IP',
  `ua`          VARCHAR(255)    NOT NULL DEFAULT ''     COMMENT 'User-Agent',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_admin_time` (`admin_id`, `create_time`),
  KEY `idx_target` (`target_type`, `target_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='后台操作日志';

SET FOREIGN_KEY_CHECKS = 1;

-- =====================================================================
-- 建表清单（23 张）
--   基础域：ct_school / ct_category / ct_user
--   商品域：ct_product / ct_product_image
--   交易域：ct_order / ct_order_log / ct_order_proof / ct_payment / ct_refund / ct_settlement
--   触达域：ct_message / ct_favorite / ct_wanted / ct_subscription / ct_alert_log /
--           ct_wx_quota / ct_product_share / ct_ai_log
--   后台域：ct_role / ct_admin / ct_config / ct_admin_log
-- =====================================================================

-- =====================================================================
-- campus-market 校园集市 · 初始化数据  v1.0
-- 目标库：campus_market    数据库：MySQL 8.0.27
-- 幂等：全部 INSERT IGNORE / ON DUPLICATE KEY UPDATE，可重复执行
--       已有的人工修改不会被覆盖（改配置请走后台「参数设置」）
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 1. 学校（22 所，覆盖 12 个省市；热门 8 所置顶）
--    说明：pinyin 存全拼，供 A-Z 索引与模糊搜索；status=1 的学校不可选、不可交易
-- ---------------------------------------------------------------------

INSERT IGNORE INTO `ct_school` (`name`, `short_name`, `province`, `city`, `pinyin`, `sort`, `is_hot`, `status`) VALUES
('北京大学',         '北大',   '北京',   '北京',   'beijingdaxue',        10,  1, 0),
('清华大学',         '清华',   '北京',   '北京',   'qinghuadaxue',        20,  1, 0),
('中国人民大学',     '人大',   '北京',   '北京',   'zhongguorenmindaxue', 30,  1, 0),
('北京航空航天大学', '北航',   '北京',   '北京',   'beijinghangkonghangtian', 40, 0, 0),
('北京理工大学',     '北理工', '北京',   '北京',   'beijingligongdaxue',  50,  0, 0),
('北京师范大学',     '北师大', '北京',   '北京',   'beijingshifandaxue',  60,  0, 0),
('中国农业大学',     '农大',   '北京',   '北京',   'zhongguonongyedaxue', 70,  0, 0),
('中央财经大学',     '央财',   '北京',   '北京',   'zhongyangcaijing',    80,  0, 0),
('复旦大学',         '复旦',   '上海',   '上海',   'fudandaxue',          90,  1, 0),
('上海交通大学',     '上交',   '上海',   '上海',   'shanghaijiaotong',   100,  1, 0),
('同济大学',         '同济',   '上海',   '上海',   'tongjidaxue',        110,  0, 0),
('华东师范大学',     '华师大', '上海',   '上海',   'huadongshifan',      120,  0, 0),
('浙江大学',         '浙大',   '浙江',   '杭州',   'zhejiangdaxue',      130,  1, 0),
('南京大学',         '南大',   '江苏',   '南京',   'nanjingdaxue',       140,  1, 0),
('东南大学',         '东大',   '江苏',   '南京',   'dongnandaxue',       150,  0, 0),
('武汉大学',         '武大',   '湖北',   '武汉',   'wuhandaxue',         160,  1, 0),
('华中科技大学',     '华科',   '湖北',   '武汉',   'huazhongkeji',       170,  0, 0),
('中山大学',         '中大',   '广东',   '广州',   'zhongshandaxue',     180,  0, 0),
('华南理工大学',     '华工',   '广东',   '广州',   'huananligong',       190,  0, 0),
('四川大学',         '川大',   '四川',   '成都',   'sichuandaxue',       200,  0, 0),
('西安交通大学',     '西交',   '陕西',   '西安',   'xianjiaotong',       210,  0, 0),
('哈尔滨工业大学',   '哈工大', '黑龙江', '哈尔滨', 'haerbingongye',      220,  0, 0);

-- ---------------------------------------------------------------------
-- 2. 分类（一级，10 个；icon 用语义标识，前端映射图标）
-- ---------------------------------------------------------------------

INSERT IGNORE INTO `ct_category` (`parent_id`, `name`, `icon`, `sort`, `status`) VALUES
(0, '数码',   'device',    10, 0),
(0, '教材',   'book',      20, 0),
(0, '考研',   'exam',      30, 0),
(0, '图书',   'library',   40, 0),
(0, '生活',   'home',      50, 0),
(0, '服饰',   'shirt',     60, 0),
(0, '运动',   'sport',     70, 0),
(0, '乐器',   'music',     80, 0),
(0, '美妆',   'beauty',    90, 0),
(0, '其他',   'more',     100, 0);

-- ---------------------------------------------------------------------
-- 3. 角色（4 个，权限码数组由后端鉴权注解解析）
-- ---------------------------------------------------------------------

INSERT IGNORE INTO `ct_role` (`code`, `name`, `perm_json`, `status`) VALUES
('SUPER_ADMIN',  '超级管理员', JSON_ARRAY('*'), 0),
('SCHOOL_ADMIN', '校级管理员', JSON_ARRAY('dashboard:view','product:*','order:view','wanted:*','refund:view'), 0),
('CS',           '客服',       JSON_ARRAY('dashboard:view','product:view','order:view','refund:arbitrate','message:send'), 0),
('FINANCE',      '财务',       JSON_ARRAY('dashboard:view','order:view','refund:execute','settlement:*','report:view'), 0);

-- ---------------------------------------------------------------------
-- 4. 管理员
--    初始账号 admin / Mk@Admin2026（BCrypt cost=10）
--    ⚠️ 首次登录必须改密；生产部署前请替换为随机密码并删除本行注释
-- ---------------------------------------------------------------------

INSERT IGNORE INTO `ct_admin` (`username`, `password`, `real_name`, `role_id`, `school_id`, `status`)
SELECT 'admin', '$2b$10$NfFPOnYVt65J2Etl9Nm1iuuHiL3YRt4x9pXuxUKSK4J95a07RDPCO', '超级管理员', r.id, NULL, 0
FROM `ct_role` r WHERE r.code = 'SUPER_ADMIN';

-- ---------------------------------------------------------------------
-- 5. 系统参数（唯一键 config_key，重复执行不产生重复行）
--    优先级：ct_config 生效值 > application.yml 兜底值；改完即时生效，无需重启
--    金额精度：DECIMAL 字符串存储，服务端按 value_type 解析为 BigDecimal
-- ---------------------------------------------------------------------

INSERT INTO `ct_config` (`config_key`, `config_value`, `value_type`, `remark`) VALUES
-- 费用（BR-02）
('mk.fee.rate',                        '0.02',      'DECIMAL', '平台服务费率，≤0 表示免服务费'),
('mk.fee.min',                         '0.50',      'DECIMAL', '最低服务费（元），费率>0 时才生效'),
('mk.fee.buyer.visible',               '0',         'INT',     '买家订单页是否展示服务费明细：0隐藏（只显示实付=标价）/1展示（标注由卖家承担）'),
-- 订单时序（FR-403 / FR-405 / FR-409）
('mk.order.pay.timeout.minutes',       '30',        'INT',     '订单支付超时（分钟），超时自动关单'),
('mk.order.auto.confirm.hours',        '72',        'INT',     '卖家交付后自动确认收货（小时）'),
('mk.order.scan.interval.seconds',     '60',        'INT',     '超时关单/自动确认扫描间隔（秒）'),
-- 退款（FR-412 ~ FR-414）
('mk.refund.handle.hours',             '48',        'INT',     '卖家处理退款时限（小时），超时自动同意'),
('mk.refund.arbitrate.hours',          '24',        'INT',     '客服仲裁时限（小时），超时提醒升级'),
-- 结算（FR-410 / FR-411）
('mk.settle.retry.intervals',          '600,3600,21600', 'STRING', '转账失败重试间隔（秒），最多 3 次'),
('mk.settle.max.retry',                '3',         'INT',     '转账最大重试次数，超过转人工'),
('mk.settle.bill.expire.hours',        '24',        'INT',     '微信转账单有效期（小时），过期需重新发起'),
-- 发布（FR-201 / FR-202）
('mk.product.max.images',              '9',         'INT',     '商品图片上限（张）'),
('mk.product.image.max.mb',            '5',         'INT',     '单图大小上限（MB），前端压缩至宽 1080px'),
('mk.product.daily.limit',             '10',        'INT',     '单用户每日发布上限（条）'),
('mk.product.contact.daily.limit',     '20',        'INT',     '单用户每日查看商品联系方式上限（次）'),
-- 求购（FR-801 ~ FR-804）
('mk.wanted.max.active',               '5',         'INT',     '单用户同时有效求购上限（条）'),
('mk.wanted.expire.days',              '15',        'INT',     '求购有效期（天）'),
('mk.wanted.contact.daily.limit',      '10',        'INT',     '单用户每日查看求购联系方式上限（次）'),
-- 提醒（FR-901 ~ FR-904）
('mk.alert.daily.limit',               '3',         'INT',     '单用户每日订阅消息推送上限（条）'),
('mk.alert.quiet.start',               '22:00',     'STRING',  '免打扰开始时间，顺延至次日 08:30 合并发送'),
('mk.alert.quiet.end',                 '08:00',     'STRING',  '免打扰结束时间'),
('mk.alert.merge.window.minutes',      '30',        'INT',     '同用户上新提醒合并窗口（分钟）'),
('mk.alert.price.drop.min',            '1.00',      'DECIMAL', '降价提醒最小降幅（元）'),
('mk.alert.price.drop.rate',           '0.05',      'DECIMAL', '降价提醒最小降幅比例（5%）'),
('mk.subscribe.max.keyword',           '10',        'INT',     '单用户关键词订阅上限（个）'),
('mk.subscribe.max.category',          '10',        'INT',     '单用户分类订阅上限（个）'),
-- 分享加权（FR-905）
('mk.share.boost.hours',               '24',        'INT',     '分享后曝光加权时长（小时）'),
('mk.share.boost.cap.hours',           '48',        'INT',     '加权累计上限（小时），防止长期霸榜'),
('mk.share.daily.limit',               '3',         'INT',     '单用户每日有效分享次数上限（次）'),
-- AI 发布助手（FR-1003 ~ FR-1006）
('mk.ai.enabled',                      'true',      'BOOL',    'AI 发布助手总开关，关闭后前端隐藏入口'),
('mk.ai.daily.limit',                  '20',        'INT',     '单用户每日 AI 生成上限（次）'),
('mk.ai.timeout.ms',                   '8000',      'INT',     'AI 单次调用超时（毫秒），超时回退规则模板'),
('mk.ai.model',                        'glm-5.3-flash', 'STRING', '文本模型标识'),
-- 客服与合规（FR-602）
('mk.support.phone',                   '400-000-0000', 'STRING', '客服电话，前台展示'),
('mk.support.email',                   'support@hyfastservice.com', 'STRING', '客服邮箱'),
('mk.support.worktime',                '09:00-21:00', 'STRING', '客服在线时段'),
-- 站点
('mk.site.base.url',                   'https://hyfastservice.com', 'STRING', '站点根地址，拼接图片与分享链接'),
('mk.site.name',                       '校园集市', 'STRING', '小程序标题'),
('mk.site.icp',                        '',          'STRING', 'ICP 备案号，留空则不展示'),
('mk.site.agreement.version',          'v1.0',      'STRING', '用户协议版本号；变更后旧版本用户需重新同意（比对 ct_user.agreement_version）'),
('mk.site.agreement.url',              'https://hyfastservice.com/mk/agreement.html', 'STRING', '用户协议页面地址'),
('mk.site.privacy.url',                'https://hyfastservice.com/mk/privacy.html',   'STRING', '隐私政策页面地址')
ON DUPLICATE KEY UPDATE
  `value_type` = VALUES(`value_type`),
  `remark`     = VALUES(`remark`);

-- =====================================================================
-- 执行后自检（人工核对，不写入数据）：
--   SELECT COUNT(*) FROM ct_school;         -- 期望 22
--   SELECT COUNT(*) FROM ct_category;       -- 期望 10
--   SELECT COUNT(*) FROM ct_config;         -- 期望 42
--   SELECT COUNT(*) FROM ct_role;           -- 期望 4
--   SELECT COUNT(*) FROM ct_admin;          -- 期望 1
--   最低可售价（费率 2%、最低服务费 0.50）：0.60 元 → 服务费 0.50，卖家实收 0.10
-- =====================================================================
