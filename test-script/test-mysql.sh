#!/usr/bin/env bash
# 真实 MySQL 集成测试。默认连接 127.0.0.1:13306，可用环境变量覆盖。
# 密码必须通过 AUDIT_MYSQL_PASSWORD 提供；不提供或无法连接时输出 SKIP。
# 只允许操作 audit_log_it_ 前缀的专用测试库。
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

if ! MYSQL_PWD="$PASS" mysql -h"$HOST" -P"$PORT" -u"$USER" --connect-timeout=5 \
    -e "SELECT 1" >/dev/null 2>&1; then
  echo "SKIP mysql integration: cannot connect to ${HOST}:${PORT}"
  exit 77
fi

MYSQL_PWD="$PASS" mysql -h"$HOST" -P"$PORT" -u"$USER" \
  -e "DROP DATABASE IF EXISTS \`${DB}\`; CREATE DATABASE \`${DB}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;" \
  || exit 1

URL="jdbc:mysql://${HOST}:${PORT}/${DB}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
REPORT="audit-log-demo/target/surefire-reports/TEST-com.demo.FullScenarioTest.xml"
rm -f "$REPORT"

mvn -o -q -pl audit-log-demo -am test \
  -Dtest=FullScenarioTest \
  -DfailIfNoTests=false \
  -Daudit.test.datasource.url="$URL" \
  -Daudit.test.datasource.driver=com.mysql.cj.jdbc.Driver \
  -Daudit.test.datasource.username="$USER" \
  -Daudit.test.datasource.password="$PASS" \
  -Daudit.test.schema=classpath:schema-mysql.sql
status=$?
if [ "$status" -ne 0 ]; then
  exit "$status"
fi

if [ ! -f "$REPORT" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$REPORT"; then
  echo "ERROR: FullScenarioTest did not run; refusing a 0-test success" >&2
  exit 1
fi