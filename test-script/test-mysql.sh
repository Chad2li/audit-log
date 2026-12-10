#!/usr/bin/env bash
# 真实 MySQL 集成测试。默认连接 127.0.0.1:13306，可用环境变量覆盖。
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

if ! MYSQL_PWD="$PASS" mysql -h"$HOST" -P"$PORT" -u"$USER" --connect-timeout=5 \
    -e "SELECT 1" >/dev/null 2>&1; then
  echo "SKIP mysql integration: cannot connect to ${HOST}:${PORT}"
  exit 0
fi

MYSQL_PWD="$PASS" mysql -h"$HOST" -P"$PORT" -u"$USER" \
  -e "DROP DATABASE IF EXISTS \`${DB}\`; CREATE DATABASE \`${DB}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;" \
  || exit 1

URL="jdbc:mysql://${HOST}:${PORT}/${DB}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"

exec mvn -o -q -pl audit-log-demo -am test \
  -Dtest=FullScenarioTest \
  -DfailIfNoTests=false \
  -Daudit.test.datasource.url="$URL" \
  -Daudit.test.datasource.driver=com.mysql.cj.jdbc.Driver \
  -Daudit.test.datasource.username="$USER" \
  -Daudit.test.datasource.password="$PASS" \
  -Daudit.test.schema=classpath:schema-mysql.sql
