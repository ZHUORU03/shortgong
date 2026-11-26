-- =====================================================================
-- 增量变更 v1.0 → v1.1 · 2026-10-25
--
-- 背景：接口设计阶段确认 2 项产品决策（D15 / D16），需要落库：
--   D15 买家侧服务费展示改为后台可配（当前 0 = 隐藏）
--   D16 提醒总开关、协议同意状态从 Redis 迁到 ct_user（Redis 清库不丢）
--
-- 配套：schema.sql / data.sql 已同步（新建库直接含上述列与键）。
--       本脚本用于**已建库**的增量升级。
--
-- 特性：幂等，可重复执行。已存在的列跳过，已存在的键只更新 remark 不动值
--       （避免把后台改过的配置覆盖回默认值）。
--
-- 执行：
--   scp 到服务器后 → docker exec -i mk-mysql mysql -uroot -p'***' campus_market < 本文件
-- =====================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 1. ct_user 新增 3 列
--    为什么不用 Redis 存：
--      - 提醒开关：Redis 清库/重启 → 用户"关了的提醒又开始收到"，会被投诉
--      - 协议同意：合规要求"同意留痕"，必须有可举证的写入记录（版本 + 时间）
--    表当前约 3 万行，ADD COLUMN 走 INSTANT/INPLACE，秒级完成，不锁业务。
-- ---------------------------------------------------------------------

DROP PROCEDURE IF EXISTS `mk_add_column_if_absent`;

DELIMITER $$
CREATE PROCEDURE `mk_add_column_if_absent`(
  IN p_table  VARCHAR(64),
  IN p_column VARCHAR(64),
  IN p_ddl    TEXT
)
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME   = p_table
       AND COLUMN_NAME  = p_column
  ) THEN
    SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN ', p_ddl);
    PREPARE stmt FROM @ddl;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL `mk_add_column_if_absent`('ct_user', 'alert_enabled',
  "`alert_enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '提醒总开关 1开 0关；只影响订阅类提醒，订单类系统消息不受影响' AFTER `status`");

CALL `mk_add_column_if_absent`('ct_user', 'agreement_version',
  "`agreement_version` VARCHAR(16) NOT NULL DEFAULT '' COMMENT '已同意的协议版本，空=未同意；与 ct_config mk.site.agreement.version 比对' AFTER `alert_enabled`");

CALL `mk_add_column_if_absent`('ct_user', 'agreement_time',
  "`agreement_time` DATETIME NULL DEFAULT NULL COMMENT '最近一次同意协议时间（合规留痕，争议时举证）' AFTER `agreement_version`");

DROP PROCEDURE IF EXISTS `mk_add_column_if_absent`;

-- ---------------------------------------------------------------------
-- 2. ct_config 新增 5 个键（37 → 42）
--    ON DUPLICATE KEY UPDATE 只刷 remark：不覆盖后台已改过的 config_value
-- ---------------------------------------------------------------------

INSERT INTO `ct_config` (`config_key`, `config_value`, `value_type`, `remark`) VALUES
('mk.fee.buyer.visible',               '0',         'INT',     '买家订单页是否展示服务费明细：0隐藏（只显示实付=标价）/1展示（标注由卖家承担）'),
('mk.product.contact.daily.limit',     '20',        'INT',     '单用户每日查看商品联系方式上限（次）'),
('mk.site.agreement.version',          'v1.0',      'STRING', '用户协议版本号；变更后旧版本用户需重新同意（比对 ct_user.agreement_version）'),
('mk.site.agreement.url',              'https://hyfastservice.com/mk/agreement.html', 'STRING', '用户协议页面地址'),
('mk.site.privacy.url',                'https://hyfastservice.com/mk/privacy.html',   'STRING', '隐私政策页面地址')
ON DUPLICATE KEY UPDATE
  `value_type` = VALUES(`value_type`),
  `remark`     = VALUES(`remark`);

-- ---------------------------------------------------------------------
-- 3. 自检（应回显 42 / 3 / 0）
-- ---------------------------------------------------------------------

SELECT COUNT(*) AS config_count FROM `ct_config`;

SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'ct_user'
   AND COLUMN_NAME IN ('alert_enabled', 'agreement_version', 'agreement_time')
 ORDER BY ORDINAL_POSITION;

-- 存量用户默认是 ''（未同意）。当前库无用户数据，无需回填。
-- 若在有存量用户的库上执行，建议把老用户视为已同意当前版本，避免老用户被强制弹协议：
--   UPDATE `ct_user` SET `agreement_version` = 'v1.0', `agreement_time` = NOW()
--    WHERE `agreement_version` = '' AND `status` = 0;
SELECT SUM(`agreement_version` = '') AS not_agreed_count FROM `ct_user`;
