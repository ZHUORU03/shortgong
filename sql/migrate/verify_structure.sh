#!/usr/bin/env bash
# schema.sql ↔ 生产库 结构体检
# 做法：临时库导入 schema.sql，与 campus_market 逐表逐列比对，最后 drop 临时库
set -euo pipefail

TMPDB=mk_verify_ddl
SCHEMA=/opt/campus-market/sql-upload/schema.sql

echo "== 1. 建临时库并导入 schema.sql =="
docker exec mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -e "DROP DATABASE IF EXISTS mk_verify_ddl; CREATE DATABASE mk_verify_ddl DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;"' </dev/null
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot --default-character-set=utf8mb4 mk_verify_ddl' < "$SCHEMA"
echo "导入成功（语法有效）"

echo
echo "== 2. 逐列比对（应为空）=="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -t --default-character-set=utf8mb4' <<'SQL'
SELECT t.TABLE_NAME, t.COLUMN_NAME, t.COLUMN_TYPE, '缺失于生产库' AS diff
  FROM information_schema.COLUMNS t
 WHERE t.TABLE_SCHEMA = 'mk_verify_ddl'
   AND NOT EXISTS (
       SELECT 1 FROM information_schema.COLUMNS p
        WHERE p.TABLE_SCHEMA = 'campus_market'
          AND p.TABLE_NAME = t.TABLE_NAME
          AND p.COLUMN_NAME = t.COLUMN_NAME
          AND p.COLUMN_TYPE = t.COLUMN_TYPE
          AND p.IS_NULLABLE = t.IS_NULLABLE)
UNION ALL
SELECT p.TABLE_NAME, p.COLUMN_NAME, p.COLUMN_TYPE, '多出于生产库' AS diff
  FROM information_schema.COLUMNS p
 WHERE p.TABLE_SCHEMA = 'campus_market'
   AND NOT EXISTS (
       SELECT 1 FROM information_schema.COLUMNS t
        WHERE t.TABLE_SCHEMA = 'mk_verify_ddl'
          AND t.TABLE_NAME = p.TABLE_NAME
          AND t.COLUMN_NAME = p.COLUMN_NAME
          AND t.COLUMN_TYPE = p.COLUMN_TYPE
          AND t.IS_NULLABLE = p.IS_NULLABLE);
SQL

echo
echo "== 3. 索引对象数比对（两库应相同）=="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -t --default-character-set=utf8mb4' <<'SQL'
SELECT table_schema,
       COUNT(DISTINCT CONCAT(table_name, ':', index_name)) AS index_objects,
       COUNT(DISTINCT table_name)                          AS tables_cnt
  FROM information_schema.STATISTICS
 WHERE table_schema IN ('campus_market', 'mk_verify_ddl')
 GROUP BY table_schema;
SQL

echo
echo "== 4. ct_user 关键列（两库）=="
docker exec -i mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -t --default-character-set=utf8mb4' <<'SQL'
SELECT table_schema, column_name, column_type, is_nullable, column_default
  FROM information_schema.COLUMNS
 WHERE table_name = 'ct_user'
   AND column_name IN ('status','alert_enabled','agreement_version','agreement_time')
   AND table_schema IN ('campus_market','mk_verify_ddl')
 ORDER BY column_name, table_schema DESC;
SQL

echo
echo "== 5. 清理临时库 =="
docker exec mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -e "DROP DATABASE mk_verify_ddl;"' </dev/null
docker exec mk-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B -e "SHOW DATABASES;"' </dev/null | tr '\n' ' '
echo
echo "剩余库如上（应只有业务库 + 系统库）"
