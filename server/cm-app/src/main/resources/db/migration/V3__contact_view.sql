-- ---------------------------------------------------------------------
-- V3：联系方式查看留痕表（档 5，O07 使用；档 6 的求购联系方式复用）
--
-- 为什么不写进 ct_order_log：
--   那张表是「订单状态流转日志」，订单详情的时间线直接由它渲染。
--   「谁看了谁的号码」既不是状态流转，也不该出现在双方可见的时间线上
--   （知道对方刚看过自己号码，容易引发骚扰）。
--   但争议举证又必须有据可查，所以单独一张表。
--
-- 为什么用 biz_type + biz_id 而不是 order_id：
--   求购（W04）同样需要留痕与日限额统计，字段完全一样。
--   一张表服务两类业务，避免以后出现两张只差表名的表。
-- ---------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `ct_contact_view` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `biz_type`    VARCHAR(16)     NOT NULL                COMMENT '业务类型 ORDER/WANTED',
  `biz_id`      BIGINT UNSIGNED NOT NULL                COMMENT '业务主键（订单 ID / 求购 ID）',
  `viewer_id`   BIGINT UNSIGNED NOT NULL                COMMENT '查看人 ID',
  `viewed_id`   BIGINT UNSIGNED NOT NULL                COMMENT '被查看人 ID',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '查看时间',
  PRIMARY KEY (`id`),
  KEY `idx_biz` (`biz_type`, `biz_id`, `create_time`),
  KEY `idx_viewer_type_time` (`viewer_id`, `biz_type`, `create_time`),
  KEY `idx_viewed_time` (`viewed_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='联系方式查看留痕（争议举证 / 频次统计）';
