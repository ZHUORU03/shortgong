#!/usr/bin/env bash
# =====================================================================
# campus-market · 索引验证脚本
# 用法：bash verify_index.sh
# 行为：建临时库 mk_perf（不影响 campus_market）→ 造数 → 打印 12 条关键 SQL
#       的 EXPLAIN / EXPLAIN ANALYZE → 删除临时库
# 判定：除「搜索 LIKE」外，出现 type=ALL 或「大结果集 + Using filesort」即为索引失效
# =====================================================================
set -uo pipefail

ENV_FILE=/opt/campus-market/.env
[ -f "$ENV_FILE" ] && set -a && . "$ENV_FILE" && set +a
ROOT_PW="${MYSQL_ROOT_PASSWORD:?需要在 .env 中设置 MYSQL_ROOT_PASSWORD}"
MK_PW="${MK_DB_PASSWORD:?需要在 .env 中设置 MK_DB_PASSWORD}"
SCHEMA=${SCHEMA_FILE:-/opt/campus-market/sql/schema.sql}
TMPDB=mk_perf

R() { docker exec -i -e MYSQL_PWD="$ROOT_PW" mk-mysql mysql --default-character-set=utf8mb4 -uroot "$@"; }
M() { docker exec -i -e MYSQL_PWD="$MK_PW"   mk-mysql mysql --default-character-set=utf8mb4 -umk "$@"; }

echo "=== 0. 建临时库 $TMPDB（mk 账号无建库权限，符合最小权限）==="
R -e "DROP DATABASE IF EXISTS $TMPDB; CREATE DATABASE $TMPDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci; GRANT ALL ON $TMPDB.* TO 'mk'@'%';" 2>&1 | grep -v Warning
docker exec -i -e MYSQL_PWD="$MK_PW" mk-mysql mysql --default-character-set=utf8mb4 -umk "$TMPDB" < "$SCHEMA" 2>&1 | grep -v Warning
echo "temp tables: $(R -N -e "select count(*) from information_schema.tables where table_schema='$TMPDB';")"

echo
echo "=== 1. 造数：6000 商品 / 5000 订单 / 3000 求购 / 2 万消息 / 1 万收藏 / 3000 结算 / 2 万提醒 ==="
M "$TMPDB" -e "
SET SESSION cte_max_recursion_depth = 30000;

INSERT INTO ct_product (school_id,seller_id,category_id,title,description,price,cond_level,cover_url,image_count,delivery_type,meet_place,status,rank_time,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<6000)
SELECT 1+(n%22), 1+(n%300), 1+(n%10), CONCAT('二手商品 ',n,' 机械键盘 台灯 教材'), '描述文本', 10+(n%500), 1+(n%4), '', 1, 0, '东门', IF(n%20=0,3,0), NOW()-INTERVAL n MINUTE, NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_order (order_no,school_id,product_id,buyer_id,seller_id,product_title,total_amount,platform_fee,settle_amount,pay_expire_time,trade_status,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<5000)
SELECT CONCAT('CM',LPAD(n,10,'0')), 1+(n%22), n, IF(n<=400,1,1+(n%800)), 1+(n%300), CONCAT('商品',n), 100.00, 2.00, 98.00, NOW()-INTERVAL (n%120) MINUTE, n%7, NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_wanted (school_id,user_id,category_id,title,budget_min,budget_max,status,expire_time,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<3000)
SELECT 1+(n%22), 1+(n%800), 1+(n%10), CONCAT('求购机械键盘 ',n), 50, 300, IF(n%15=0,1,0), NOW()+INTERVAL (n%20) DAY, NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_message (user_id,type,title,content,biz_type,biz_id,is_read,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<20000)
SELECT 1+(n%800), 1+(n%3), '标题', '正文内容', 'ORDER', n, IF(n%3=0,1,0), NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_favorite (user_id,product_id,price_on_favorite,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<10000)
SELECT 1+(n%800), 1+(n%6000), 100.00, NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_settlement (order_id,seller_id,total_amount,platform_fee,amount,status,out_bill_no,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<3000)
SELECT n, IF(n<=300,55,1+(n%300)), 100.00, 2.00, 98.00, IF(n%10=0,3,0), CONCAT('B',LPAD(n,10,'0')), NOW()-INTERVAL n MINUTE FROM seq;

INSERT INTO ct_alert_log (user_id,biz_type,biz_id,channel,result,send_date,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<20000)
SELECT 1+(n%800), 1+(n%3), 1+(n%6000), 1+(n%2), 1, CURDATE()-INTERVAL (n%30) DAY, NOW()-INTERVAL n MINUTE FROM seq;
" 2>&1 | grep -v Warning

M -N "$TMPDB" -e "SELECT CONCAT('product=',(SELECT COUNT(*) FROM ct_product),' order=',(SELECT COUNT(*) FROM ct_order),' wanted=',(SELECT COUNT(*) FROM ct_wanted),' message=',(SELECT COUNT(*) FROM ct_message),' favorite=',(SELECT COUNT(*) FROM ct_favorite),' settlement=',(SELECT COUNT(*) FROM ct_settlement),' alert=',(SELECT COUNT(*) FROM ct_alert_log));"

echo
echo "=== 2. 首页 / 分类页（期望 idx_school_status_rank、idx_school_cat_status_rank，无 filesort）==="
M -t "$TMPDB" -e "EXPLAIN SELECT id,title,price,cover_url FROM ct_product WHERE school_id=1 AND status=0 ORDER BY rank_time DESC, id DESC LIMIT 20;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT id,title,price FROM ct_product WHERE school_id=1 AND category_id=4 AND status=0 ORDER BY rank_time DESC, id DESC LIMIT 20;"

echo
echo "=== 3. 搜索（LIKE '%kw%' 允许全扫，但应被 school_id+status 压到千行内）==="
M -t "$TMPDB" -e "EXPLAIN SELECT id,title FROM ct_product WHERE school_id=1 AND status=0 AND title LIKE '%机械%' LIMIT 20;"

echo
echo "=== 4. 我的订单（全部 / 按状态；重度买家 406 单）==="
M -t "$TMPDB" -e "EXPLAIN SELECT id,order_no FROM ct_order WHERE buyer_id=1 ORDER BY create_time DESC, id DESC LIMIT 10;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT id,order_no FROM ct_order WHERE buyer_id=1 AND trade_status=1 ORDER BY create_time DESC, id DESC LIMIT 10;"

echo
echo "=== 5. 超时关单 / 自动确认（每分钟扫描，期望 range + Using index）==="
M -t "$TMPDB" -e "EXPLAIN SELECT id FROM ct_order WHERE trade_status=0 AND pay_expire_time < NOW() LIMIT 100;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT id FROM ct_order WHERE trade_status=2 AND auto_confirm_time < NOW() LIMIT 100;"

echo
echo "=== 6. 求购广场 / 未读数 / 降价 fanout / 我的收入 / 提醒去重 ==="
M -t "$TMPDB" -e "EXPLAIN SELECT id,title FROM ct_wanted WHERE school_id=1 AND status=0 AND expire_time > NOW() ORDER BY create_time DESC LIMIT 20;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT COUNT(*) FROM ct_message WHERE user_id=77 AND is_read=0;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT user_id FROM ct_favorite WHERE product_id=1234;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT id,amount FROM ct_settlement WHERE seller_id=55 AND status=3 ORDER BY create_time DESC LIMIT 10;"
echo
M -t "$TMPDB" -e "EXPLAIN SELECT 1 FROM ct_alert_log WHERE user_id=77 AND biz_type=2 AND biz_id=1234 AND create_time > NOW() - INTERVAL 7 DAY LIMIT 1;"

echo
echo "=== 7. 真实耗时：首页 / 超时扫描 / 我的收入 ==="
M -t "$TMPDB" -e "EXPLAIN ANALYZE SELECT id,title FROM ct_product WHERE school_id=1 AND status=0 ORDER BY rank_time DESC, id DESC LIMIT 20;" 2>&1 | tail -4
echo
M -t "$TMPDB" -e "EXPLAIN ANALYZE SELECT id FROM ct_order WHERE trade_status=0 AND pay_expire_time < NOW() LIMIT 100;" 2>&1 | tail -4
echo
M -t "$TMPDB" -e "EXPLAIN ANALYZE SELECT id,amount FROM ct_settlement WHERE seller_id=55 AND status=3 ORDER BY create_time DESC LIMIT 10;" 2>&1 | tail -4

echo
echo "=== 8. 清理临时库 ==="
R -e "DROP DATABASE $TMPDB;" 2>&1 | grep -v Warning
R -N -e "SELECT CONCAT('remaining: ', GROUP_CONCAT(schema_name)) FROM information_schema.schemata WHERE schema_name NOT IN ('mysql','information_schema','performance_schema','sys');"
