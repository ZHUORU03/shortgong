-- ---------------------------------------------------------------------
-- V2：订单号注释口径修正（纯注释变更，不改类型、不改默认值、不动索引）
--
-- 背景：V1 基线里写的是「CM + yyyyMMddHHmmss + 3 位随机」，实际实现改成了
-- 6 位进程内序号（3 位随机在同秒 20 单时碰撞率约 17%）。V1 已被生产库 baseline，
-- checksum 锁死不能改，所以用增量迁移把注释改成与代码一致。
--
-- 安全性：MySQL 8 对「只改 COMMENT」的 MODIFY COLUMN 是 INSTANT 操作，
-- 不重建表、不锁表；列定义与 V1 完全一致（VARCHAR(32) NOT NULL），
-- uk_order_no 唯一索引会原样保留。
-- ---------------------------------------------------------------------

ALTER TABLE `ct_order`
  MODIFY COLUMN `order_no` VARCHAR(32) NOT NULL
  COMMENT '业务单号 CM+yyyyMMddHHmmss+6位序号（进程内自增；唯一性由 uk_order_no 兜底）';
