-- =====================================================================
-- Flyway V8：卖家收款钱包（免确认收款授权）
--
-- 背景：从 magic-senior 迁移「商家转账免确认收款」能力。
-- 说明：
--   · 只新增表与列，不修改任何既有码值语义，旧代码回滚后仍可运行；
--   · 钱包按用户惰性创建（首次授权时 INSERT IGNORE），不做批量回填。
-- =====================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS ct_user_wallet (
  id                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id              BIGINT       NOT NULL COMMENT '用户ID',
  openid               VARCHAR(64)  NOT NULL COMMENT '微信openid',
  transfer_auth_status CHAR(1)      NOT NULL DEFAULT '0' COMMENT '0未授权 1授权中 2已授权',
  out_authorization_no VARCHAR(64)  NULL COMMENT '商户授权单号（申请时生成）',
  authorization_id     VARCHAR(64)  NULL COMMENT '微信授权ID（授权成功后回写）',
  auth_time            DATETIME     NULL COMMENT '授权生效时间',
  last_transfer_no     VARCHAR(64)  NULL COMMENT '最近一次转账单号',
  last_transfer_time   DATETIME     NULL COMMENT '最近一次转账时间',
  fail_reason          VARCHAR(300) NULL COMMENT '失败原因',
  create_time          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user (user_id),
  UNIQUE KEY uk_out_auth_no (out_authorization_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户收款钱包/转账授权';

-- 结算单补充转账模式审计：AUTH=免确认授权，CONFIRM=需收款人确认
ALTER TABLE ct_settlement
  ADD COLUMN transfer_mode    VARCHAR(16) NULL COMMENT '本次转账模式：AUTH免确认/CONFIRM需确认' AFTER status,
  ADD COLUMN authorization_id VARCHAR(64) NULL COMMENT '本次转账使用的微信授权ID' AFTER transfer_mode;
