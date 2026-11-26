-- =====================================================================
-- campus-market · 约束验证脚本
-- 用法：mysql --force --unbuffered < verify_constraint.sql
--       必须带 --force（遇错继续）；--unbuffered 让结果逐条刷出。
--       注意：经 docker exec 转发时 stdout/stderr 仍可能错行一行，请以 ERROR 里的
--       「at line N」对照本文件行号确认是哪个用例，不要只看前后顺序。
-- 说明：每条「应报错」的语句都必须返回 ERROR 才能算通过（CHECK 3819 / 唯一键 1062）
--       脚本末尾自行清理测试数据，不污染业务表
-- =====================================================================

SET NAMES utf8mb4;

-- 0. 清理上次可能残留
DELETE FROM ct_refund  WHERE refund_no LIKE 'VC%';
DELETE FROM ct_order   WHERE order_no  LIKE 'VC%';
DELETE FROM ct_product WHERE title     LIKE 'VC-%';
DELETE FROM ct_user    WHERE openid    LIKE 'vc_%';

-- 1. 准备基础数据
INSERT INTO ct_user (openid, nickname, phone_hash, phone_tail)
VALUES ('vc_buyer', '验证买家', REPEAT('b', 64), '0001'),
       ('vc_seller', '验证卖家', REPEAT('c', 64), '0002');

INSERT INTO ct_product (school_id, seller_id, category_id, title, price, rank_time)
VALUES (1, (SELECT id FROM ct_user WHERE openid = 'vc_seller'), 1, 'VC-正常商品', 100.00, NOW());

SET @pid = (SELECT id FROM ct_product WHERE title = 'VC-正常商品' ORDER BY id DESC LIMIT 1);
SET @buyer = (SELECT id FROM ct_user WHERE openid = 'vc_buyer');
SET @seller = (SELECT id FROM ct_user WHERE openid = 'vc_seller');

SELECT '--- 用例 1：金额恒等式不成立（100 ≠ 2 + 99），应报 ERROR 3819 ---' AS step;
INSERT INTO ct_order (order_no, school_id, product_id, buyer_id, seller_id, product_title,
                      total_amount, platform_fee, settle_amount, pay_expire_time)
VALUES ('VC-1', 1, @pid, @buyer, @seller, 'VC-正常商品', 100.00, 2.00, 99.00, NOW() + INTERVAL 30 MINUTE);

SELECT '--- 用例 2：金额正确，应成功 ---' AS step;
INSERT INTO ct_order (order_no, school_id, product_id, buyer_id, seller_id, product_title,
                      total_amount, platform_fee, settle_amount, pay_expire_time)
VALUES ('VC-1', 1, @pid, @buyer, @seller, 'VC-正常商品', 100.00, 2.00, 98.00, NOW() + INTERVAL 30 MINUTE);

SELECT '--- 用例 3：同一商品第二个有效订单，应报 ERROR 1062 ---' AS step;
INSERT INTO ct_order (order_no, school_id, product_id, buyer_id, seller_id, product_title,
                      total_amount, platform_fee, settle_amount, pay_expire_time)
VALUES ('VC-2', 1, @pid, @seller, @buyer, 'VC-正常商品', 100.00, 2.00, 98.00, NOW() + INTERVAL 30 MINUTE);

SELECT '--- 用例 4：取消后 active_flag 置 NULL，应允许新订单 ---' AS step;
UPDATE ct_order SET trade_status = 4, cancel_time = NOW(), cancel_reason = 'VC 取消' WHERE order_no = 'VC-1';
INSERT INTO ct_order (order_no, school_id, product_id, buyer_id, seller_id, product_title,
                      total_amount, platform_fee, settle_amount, pay_expire_time)
VALUES ('VC-3', 1, @pid, @buyer, @seller, 'VC-正常商品', 100.00, 2.00, 98.00, NOW() + INTERVAL 30 MINUTE);

SELECT '--- 用例 5：售价 0，应报 ERROR 3819 ---' AS step;
INSERT INTO ct_product (school_id, seller_id, category_id, title, price, rank_time)
VALUES (1, @seller, 1, 'VC-零元商品', 0, NOW());

SELECT '--- 用例 6：求购预算倒挂（500 < 100），应报 ERROR 3819 ---' AS step;
INSERT INTO ct_wanted (school_id, user_id, category_id, title, budget_min, budget_max, expire_time)
VALUES (1, @buyer, 1, 'VC-求购', 500.00, 100.00, NOW() + INTERVAL 15 DAY);

SELECT '--- 用例 7：同一订单第二笔处理中退款，应报 ERROR 1062 ---' AS step;
SET @oid = (SELECT id FROM ct_order WHERE order_no = 'VC-3');
INSERT INTO ct_refund (refund_no, order_id, buyer_id, seller_id, amount, reason_type, reason, expire_time)
VALUES ('VC-R1', @oid, @buyer, @seller, 100.00, 2, '与描述不符，申请退款', NOW() + INTERVAL 48 HOUR);
INSERT INTO ct_refund (refund_no, order_id, buyer_id, seller_id, amount, reason_type, reason, expire_time)
VALUES ('VC-R2', @oid, @buyer, @seller, 100.00, 2, '重复申请，应被拒绝', NOW() + INTERVAL 48 HOUR);

SELECT '--- 用例 8：手机号 hash 重复注册，应报 ERROR 1062 ---' AS step;
INSERT INTO ct_user (openid, nickname, phone_hash, phone_tail)
VALUES ('vc_buyer2', '验证买家2', REPEAT('b', 64), '0001');

SELECT '--- 用例 9：生成列取值核对（期望：VC-1 为 NULL，VC-3 为 1）---' AS step;
SELECT order_no, trade_status, active_flag FROM ct_order WHERE order_no LIKE 'VC%' ORDER BY order_no;

-- 清理
DELETE FROM ct_refund  WHERE refund_no LIKE 'VC%';
DELETE FROM ct_order   WHERE order_no  LIKE 'VC%';
DELETE FROM ct_product WHERE title     LIKE 'VC-%';
DELETE FROM ct_user    WHERE openid    LIKE 'vc_%';

SELECT '--- 清理后行数（均应大于等于 0，且测试数据为 0）---' AS step;
SELECT (SELECT COUNT(*) FROM ct_order WHERE order_no LIKE 'VC%')   AS vc_orders,
       (SELECT COUNT(*) FROM ct_product WHERE title LIKE 'VC-%')   AS vc_products,
       (SELECT COUNT(*) FROM ct_user WHERE openid LIKE 'vc_%')     AS vc_users;
