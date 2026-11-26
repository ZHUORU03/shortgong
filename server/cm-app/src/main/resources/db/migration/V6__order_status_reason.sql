-- ---------------------------------------------------------------------
-- V6：ct_order 增加 status_reason 列（档 AD20 标记异常单）
--
-- 背景：AdminOpsMapper.remarkOrder 一直写 UPDATE ct_order SET status_reason = ...
--   但 ct_order 从建表起就没有这一列（schema.sql 的 ct_order 只有 cancel_reason），
--   AD20「标记异常单」在线上必 500（Unknown column 'status_reason'）。
--
-- 设计：
--   · NOT NULL DEFAULT ''：与 ct_product.status_reason 同款口径（无说明即空串），
--     历史行无需回填，新旧行读出来都是确定值，Java 侧不用判 null；
--   · AD20 是内部备注、不影响状态机（trade_status 不变），所以列注释里写明；
--   · sql/schema.sql 的 ct_order 定义已同步补该列（注释标注由本迁移引入），
--     新库走 V1 基线（由 schema.sql 再生成）即自带，存量库靠本迁移。
-- ---------------------------------------------------------------------

ALTER TABLE `ct_order`
  ADD COLUMN `status_reason` VARCHAR(200) NOT NULL DEFAULT ''
  COMMENT '管理端标记的异常说明（AD20，不影响状态机） AFTER `cancel_reason`';
