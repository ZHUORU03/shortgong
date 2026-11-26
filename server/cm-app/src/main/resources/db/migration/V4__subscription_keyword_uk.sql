-- ---------------------------------------------------------------------
-- V4：订阅关键词唯一索引（档 7，M06 新增订阅幂等用）
--
-- 背景：ct_subscription 原有 uk_user_type_target(user_id, type, target_id)
--   只能兜「分类订阅」的重复（分类订阅 target_id 非空）；
--   关键词订阅 target_id 为 NULL，MySQL 唯一键对 NULL 不冲突，
--   导致「重复订阅同一关键词」无法靠 1062 判重。
--
-- 修法：新增 uk_user_type_keyword(user_id, type, keyword)，与 target 索引互补：
--   · 分类订阅 keyword=NULL → 本索引不生效，仍由 uk_user_type_target 兜；
--   · 关键词订阅 keyword 非空 → 本索引生效，重复 INSERT 报 1062。
--   两个唯一索引各自覆盖一类，关键词/分类订阅都能「INSERT 捕 1062」实现幂等，
--   与下单域的 uk_product_active 同款纪律（先查后插有竞态，不可用）。
-- ---------------------------------------------------------------------

ALTER TABLE `ct_subscription`
  ADD UNIQUE KEY `uk_user_type_keyword` (`user_id`, `type`, `keyword`);
