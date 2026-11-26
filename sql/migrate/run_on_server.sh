#!/usr/bin/env bash
# campus-market v1.1 增量变更执行脚本（服务器端运行）
# 幂等：可重复执行
set -euo pipefail

cd /opt/campus-market
BK=/opt/backup/migrate-20261025
mkdir -p "$BK"

echo "== 1. 执行前备份 =="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --routines=false --triggers=false campus_market' > "$BK/before_v1.1.sql"
ls -lh "$BK/before_v1.1.sql" | awk '{print $5, $9}'

echo
echo "== 2. 执行前状态 =="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -t --default-character-set=utf8mb4 campus_market' <<'SQL'
SELECT COUNT(*) AS config_before FROM ct_config;
SELECT COLUMN_NAME FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA='campus_market' AND TABLE_NAME='ct_user'
   AND COLUMN_NAME IN ('alert_enabled','agreement_version','agreement_time');
SQL

echo
echo "== 3. 执行迁移脚本 =="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot --default-character-set=utf8mb4 campus_market' < sql-upload/20261025_v1.1_fee_visible_user_flags.sql

echo
echo "== 4. 执行后校验 =="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -t --default-character-set=utf8mb4 campus_market' <<'SQL'
SELECT COUNT(*) AS config_after FROM ct_config;

SELECT config_key, config_value, value_type
  FROM ct_config
 WHERE config_key IN ('mk.fee.buyer.visible','mk.product.contact.daily.limit',
                      'mk.site.agreement.version','mk.site.agreement.url','mk.site.privacy.url')
 ORDER BY config_key;

SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA='campus_market' AND TABLE_NAME='ct_user'
   AND COLUMN_NAME IN ('alert_enabled','agreement_version','agreement_time')
 ORDER BY ORDINAL_POSITION;

SELECT COUNT(*) AS tables_total FROM information_schema.TABLES WHERE TABLE_SCHEMA='campus_market';
SELECT COUNT(DISTINCT CONCAT(TABLE_NAME,':',INDEX_NAME)) AS indexes_total
  FROM information_schema.STATISTICS WHERE TABLE_SCHEMA='campus_market';
SQL

echo
echo "== 5. 重复执行一次验证幂等 =="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot --default-character-set=utf8mb4 campus_market' < sql-upload/20261025_v1.1_fee_visible_user_flags.sql > /dev/null
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B campus_market -e "SELECT COUNT(*) FROM ct_config"'
echo "幂等验证完成（上面数字应为 42）"
