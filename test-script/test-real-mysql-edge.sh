#!/usr/bin/env bash
# 真实 MySQL 边缘场景逐条数据比对：
# 嵌套 @Param、表别名、主键更新、INSERT IGNORE（单行/多行部分忽略）、
# UPDATE/DELETE 超限 rowCount（WHERE 列被修改）。
# 默认连接 127.0.0.1:13306；密码通过 AUDIT_MYSQL_PASSWORD 提供；不可连接时 SKIP。
set -uo pipefail
cd "$(dirname "$0")/.."

HOST="${AUDIT_MYSQL_HOST:-127.0.0.1}"
PORT="${AUDIT_MYSQL_PORT:-13306}"
USER="${AUDIT_MYSQL_USER:-root}"
PASS="${AUDIT_MYSQL_PASSWORD:-}"
DB="${AUDIT_MYSQL_EDGE_DB:-audit_log_it_mysql_edge}"

case "$DB" in
  audit_log_it_*) ;;
  *) echo "refuse to drop non-test database: $DB" >&2; exit 1 ;;
esac
if ! printf '%s' "$DB" | grep -Eq '^audit_log_it_[A-Za-z0-9_]+$'; then
  echo "refuse to drop database with unsafe name: $DB" >&2
  exit 1
fi

MYSQL=(mysql -h"$HOST" -P"$PORT" -u"$USER" --connect-timeout=5)
if ! MYSQL_PWD="$PASS" "${MYSQL[@]}" -e "SELECT 1" >/dev/null 2>&1; then
  echo "SKIP mysql edge verification: cannot connect to ${HOST}:${PORT}"
  exit 77
fi

MYSQL_PWD="$PASS" "${MYSQL[@]}" \
  -e "DROP DATABASE IF EXISTS \`${DB}\`; CREATE DATABASE \`${DB}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;" \
  || exit 1

URL="jdbc:mysql://${HOST}:${PORT}/${DB}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
REPORT="audit-log-demo/target/surefire-reports/TEST-com.demo.RealMysqlEdgeVerificationTest.xml"
rm -f "$REPORT"

echo "== MySQL 边缘场景测试 =="
mvn -o -q -pl audit-log-demo -am test \
  -DfailIfNoTests=false \
  -Dtest=RealMysqlEdgeVerificationTest \
  -Daudit.test.datasource.url="$URL" \
  -Daudit.test.datasource.driver=com.mysql.cj.jdbc.Driver \
  -Daudit.test.datasource.username="$USER" \
  -Daudit.test.datasource.password="$PASS" \
  -Daudit.test.schema=classpath:schema-mysql.sql || exit $?
if [ ! -f "$REPORT" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$REPORT"; then
  echo "ERROR: $REPORT did not run; refusing a 0-test success" >&2
  exit 1
fi

query() {
  MYSQL_PWD="$PASS" "${MYSQL[@]}" -N -B "$DB" -e "$1"
}
row_query() {
  query "SELECT $1 FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.id=$2"
}
json_field() {
  row_query "COALESCE(JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.$1')),'')" "$2"
}

failures=0
check() {
  local label="$1" expected="$2" actual="$3"
  if [ "$actual" = "$expected" ]; then
    printf 'OK   %s = %s\n' "$label" "$actual"
  else
    printf 'FAIL %s: expected [%s], actual [%s]\n' "$label" "$expected" "$actual" >&2
    failures=$((failures + 1))
  fi
}

echo "== MySQL 边缘场景逐条比对 =="
check "audit_log 总行数" "10" "$(query 'SELECT COUNT(*) FROM audit_log')"
check "公共字段一致行数" "10" \
  "$(query "SELECT COUNT(*) FROM audit_log WHERE target_type='DB' AND item_code='edge.change' AND rule_code='edge-change' AND module='edge' AND title='边缘变更' AND content='边缘事件' AND status='SUCCESS' AND rule_revision=5 AND item_revision=3")"
check "content_schema_version 序列" "2,2,2,2,2,2,2,2,2,2" \
  "$(query 'SELECT GROUP_CONCAT(e.content_schema_version ORDER BY l.id) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id')"
check "operation 序列" "INSERT,UPDATE,UPDATE,UPDATE,INSERT,INSERT,UPDATE,UPDATE,DELETE,DELETE" \
  "$(query "SELECT GROUP_CONCAT(JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation')) ORDER BY l.id) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id")"
check "truncated 标记序列" "0,0,0,0,0,0,0,1,0,1" \
  "$(query "SELECT GROUP_CONCAT(IF(JSON_EXTRACT(e.content_json,'\$.truncated')=true,1,0) ORDER BY l.id) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id")"

check "1 INSERT target_key_json" '{"id":10,"name":"初始"}' "$(row_query target_key_json 1)"
check "1 INSERT update" '{"id": 10, "name": "初始", "phone": "13800000010"}' \
  "$(row_query "JSON_EXTRACT(e.content_json,'\$.update')" 1)"
check "1 INSERT original 为空" "0" "$(row_query "JSON_LENGTH(JSON_EXTRACT(e.content_json,'\$.original'))" 1)"

check "2 嵌套 UPDATE target_key_json" '{"id":10,"name":"嵌套更新"}' "$(row_query target_key_json 2)"
check "2 嵌套 UPDATE original.name" "初始" "$(json_field 'original.name' 2)"
check "2 嵌套 UPDATE update.name" "嵌套更新" "$(json_field 'update.name' 2)"
check "2 嵌套 UPDATE update 仅 name" "1" "$(row_query "JSON_LENGTH(JSON_EXTRACT(e.content_json,'\$.update'))" 2)"

check "3 别名 UPDATE original.name" "嵌套更新" "$(json_field 'original.name' 3)"
check "3 别名 UPDATE update.name" "别名更新" "$(json_field 'update.name' 3)"
check "3 别名 UPDATE target_key_json" '{"id":10,"name":"别名更新"}' "$(row_query target_key_json 3)"

check "4 主键 UPDATE original.id" "10" "$(json_field 'original.id' 4)"
check "4 主键 UPDATE update.id" "11" "$(json_field 'update.id' 4)"
check "4 主键 UPDATE update 仅 id" "1" "$(row_query "JSON_LENGTH(JSON_EXTRACT(e.content_json,'\$.update'))" 4)"
check "4 主键 UPDATE target_key_json" '{"id":11,"name":"别名更新"}' "$(row_query target_key_json 4)"

check "5 INSERT IGNORE 单行新记录 target" '{"id":12,"name":"忽略插入"}' "$(row_query target_key_json 5)"
check "5 INSERT IGNORE 单行新记录 update.name" "忽略插入" "$(json_field 'update.name' 5)"
check "6 多行 INSERT IGNORE 仅新增行 target" '{"id":13,"name":"批量忽略新"}' "$(row_query target_key_json 6)"
check "6 多行 INSERT IGNORE 仅新增行 update.name" "批量忽略新" "$(json_field 'update.name' 6)"
check "重复单行 INSERT IGNORE 未产生事件" "0" \
  "$(query "SELECT COUNT(*) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.update.name'))='重复单行'")"
check "多行 INSERT IGNORE 被忽略行未产生事件" "0" \
  "$(query "SELECT COUNT(*) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.update.name'))='重复批量'")"

check "7 UPDATE 超限行事件 original.name" "批量" "$(json_field 'original.name' 7)"
check "7 UPDATE 超限行事件 update.name" "批量改" "$(json_field 'update.name' 7)"
check "7 UPDATE 超限行事件 target id 属于批量行" "1" \
  "$(row_query "JSON_EXTRACT(l.target_key_json,'\$.id') IN (20,21,22)" 7)"
check "8 UPDATE 超限事件 truncated" "true" "$(json_field 'truncated' 8)"
check "8 UPDATE 超限事件 rowCount" "3" "$(json_field 'rowCount' 8)"
check "8 UPDATE 超限事件 recordedRows" "1" "$(json_field 'recordedRows' 8)"
check "8 UPDATE 超限事件 target_key_json" "{}" "$(row_query target_key_json 8)"

check "9 DELETE 超限行事件 original.name" "待删除" "$(json_field 'original.name' 9)"
check "9 DELETE 超限行事件 update 为空" "0" "$(row_query "JSON_LENGTH(JSON_EXTRACT(e.content_json,'\$.update'))" 9)"
check "9 DELETE 超限行事件 target id 属于待删除行" "1" \
  "$(row_query "JSON_EXTRACT(l.target_key_json,'\$.id') IN (30,31,32)" 9)"
check "10 DELETE 超限事件 truncated" "true" "$(json_field 'truncated' 10)"
check "10 DELETE 超限事件 rowCount" "3" "$(json_field 'rowCount' 10)"
check "10 DELETE 超限事件 recordedRows" "1" "$(json_field 'recordedRows' 10)"
check "10 DELETE 超限事件 target_key_json" "{}" "$(row_query target_key_json 10)"

if [ "$failures" -ne 0 ]; then
  echo "MySQL edge row verification failed: $failures" >&2
  exit 1
fi
echo "MySQL edge row verification passed (10 rows)"
