#!/usr/bin/env bash
# 真实 MySQL 集成测试与逐条数据比对。默认连接 127.0.0.1:13306，可用环境变量覆盖。
# 密码必须通过 AUDIT_MYSQL_PASSWORD 提供；不提供或无法连接时输出 SKIP。
# 只允许操作 audit_log_it_ 前缀的专用测试库。
#
# 分两段执行：
#   1. FullScenarioTest / AuditIntegrationTest：全场景集成；
#   2. RealMysqlRowVerificationTest：生成 4 条确定性审计记录；
#   3. 用 mysql 客户端逐列核对这 4 条记录（METHOD/DB、content_json、target_key_json 等）。
set -uo pipefail
cd "$(dirname "$0")/.."

HOST="${AUDIT_MYSQL_HOST:-127.0.0.1}"
PORT="${AUDIT_MYSQL_PORT:-13306}"
USER="${AUDIT_MYSQL_USER:-root}"
PASS="${AUDIT_MYSQL_PASSWORD:-}"
DB="${AUDIT_MYSQL_DB:-audit_log_it_mysql}"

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
  echo "SKIP mysql integration: cannot connect to ${HOST}:${PORT}"
  exit 77
fi

MYSQL_PWD="$PASS" "${MYSQL[@]}" \
  -e "DROP DATABASE IF EXISTS \`${DB}\`; CREATE DATABASE \`${DB}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;" \
  || exit 1

URL="jdbc:mysql://${HOST}:${PORT}/${DB}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
MVN_ARGS=(
  -o -q -pl audit-log-demo -am test
  -DfailIfNoTests=false
  -Daudit.test.datasource.url="$URL"
  -Daudit.test.datasource.driver=com.mysql.cj.jdbc.Driver
  -Daudit.test.datasource.username="$USER"
  -Daudit.test.datasource.password="$PASS"
  -Daudit.test.schema=classpath:schema-mysql.sql
)

REPORTS=(
  audit-log-demo/target/surefire-reports/TEST-com.demo.FullScenarioTest.xml
  audit-log-demo/target/surefire-reports/TEST-com.demo.AuditIntegrationTest.xml
  audit-log-demo/target/surefire-reports/TEST-com.demo.RealMysqlRowVerificationTest.xml
)
rm -f "${REPORTS[@]}"

echo "== MySQL 场景集成测试 =="
mvn "${MVN_ARGS[@]}" -Dtest=FullScenarioTest,AuditIntegrationTest || exit $?

echo "== MySQL 逐条数据验证测试 =="
mvn "${MVN_ARGS[@]}" -Dtest=RealMysqlRowVerificationTest || exit $?

for report in "${REPORTS[@]}"; do
  if [ ! -f "$report" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$report"; then
    echo "ERROR: $report did not run; refusing a 0-test success" >&2
    exit 1
  fi
done

query() {
  MYSQL_PWD="$PASS" "${MYSQL[@]}" -N -B "$DB" -e "$1"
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

echo "== MySQL 原始数据逐条比对 =="
check "audit_log 总行数" "4" "$(query 'SELECT COUNT(*) FROM audit_log')"
check "target_type 序列" "DB,DB,DB,METHOD" \
  "$(query 'SELECT GROUP_CONCAT(target_type ORDER BY id) FROM audit_log')"
check "item_code 序列" "user.change,user.change,user.change,scenario.shape" \
  "$(query 'SELECT GROUP_CONCAT(item_code ORDER BY id) FROM audit_log')"
check "status 序列" "SUCCESS,SUCCESS,SUCCESS,SUCCESS" \
  "$(query 'SELECT GROUP_CONCAT(status ORDER BY id) FROM audit_log')"
check "content_schema_version 序列" "2,2,2,1" \
  "$(query 'SELECT GROUP_CONCAT(content_schema_version ORDER BY l.id) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id')"

check "UPDATE title" "用户变更" \
  "$(query "SELECT title FROM audit_log WHERE item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT((SELECT content_json FROM audit_log_extra e WHERE e.event_id=audit_log.event_id),'$.operation'))='UPDATE'")"
check "UPDATE content" "用户：李四" \
  "$(query "SELECT content FROM audit_log WHERE item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT((SELECT content_json FROM audit_log_extra e WHERE e.event_id=audit_log.event_id),'$.operation'))='UPDATE'")"
check "UPDATE target_key_json" '{"id":1,"name":"李四"}' \
  "$(query "SELECT target_key_json FROM audit_log WHERE item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT((SELECT content_json FROM audit_log_extra e WHERE e.event_id=audit_log.event_id),'$.operation'))='UPDATE'")"
check "UPDATE 原值 name" "张三" \
  "$(query "SELECT JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.original.name')) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='UPDATE'")"
check "UPDATE 新值 name" "李四" \
  "$(query "SELECT JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.update.name')) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='UPDATE'")"
check "UPDATE 未变更列不出现" "0" \
  "$(query "SELECT COUNT(*) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='UPDATE' AND JSON_CONTAINS_PATH(e.content_json,'one','\$.update.phone')")"

check "INSERT 新值 phone" "13900139000" \
  "$(query "SELECT JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.update.phone')) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='INSERT'")"
check "INSERT target_key_json" '{"id":2,"name":"王五"}' \
  "$(query "SELECT l.target_key_json FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='INSERT'")"
check "DELETE 原值 name" "王五" \
  "$(query "SELECT JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.original.name')) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='DELETE'")"
check "DELETE update 为空" "0" \
  "$(query "SELECT JSON_LENGTH(JSON_EXTRACT(e.content_json,'\$.update')) FROM audit_log l JOIN audit_log_extra e ON e.event_id=l.event_id WHERE l.item_code='user.change' AND JSON_UNQUOTE(JSON_EXTRACT(e.content_json,'\$.operation'))='DELETE'")"

if [ "$failures" -ne 0 ]; then
  echo "MySQL row verification failed: $failures" >&2
  exit 1
fi
echo "MySQL row verification passed (4 rows)"
