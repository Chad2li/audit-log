#!/usr/bin/env bash
# test-script 公共函数库：仓库根目录、Maven 调用、跳过语义、数据库/安全校验与断言。
# 用法：在脚本开头执行 source "$(dirname "$0")/lib.sh" 后调用 cd_repo_root。
set -uo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHECK_FAILURES=0

cd_repo_root() {
  cd "$REPO_ROOT"
}

skip_test() {
  if [ "${AUDIT_REQUIRE_REAL:-0}" = "1" ]; then
    printf 'FAIL %s (real environment required)\n' "$*" >&2
    exit 1
  fi
  printf 'SKIP %s\n' "$*"
  exit 77
}

# mvn_test <module> [mvn args...]
mvn_test() {
  local module="$1"
  shift
  mvn -o -q -pl "$module" -am test "$@"
}

# 断言 test 报告存在且至少运行 1 个测试，防止 0-test 假成功。
assert_report_ran() {
  local report="$1"
  if [ ! -f "$report" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$report"; then
    echo "ERROR: $report did not run; refusing a 0-test success" >&2
    return 1
  fi
}

# check_eq <label> <expected> <actual>
check_eq() {
  local label="$1" expected="$2" actual="$3"
  if [ "$actual" = "$expected" ]; then
    printf 'OK   %s = %s\n' "$label" "$actual"
  else
    printf 'FAIL %s: expected [%s], actual [%s]\n' "$label" "$expected" "$actual" >&2
    CHECK_FAILURES=$((CHECK_FAILURES + 1))
  fi
}

require_test_db_name() {
  local db="$1"
  case "$db" in
    audit_log_it_*) ;;
    *) echo "refuse to drop non-test database: $db" >&2; exit 1 ;;
  esac
  if ! printf '%s' "$db" | grep -Eq '^audit_log_it_[A-Za-z0-9_]+$'; then
    echo "refuse to drop database with unsafe name: $db" >&2
    exit 1
  fi
}

# mysql_args <host> <port> <user>  (# 通过全局数组 MYSQL_CMD 返回)
mysql_init_cmd() {
  local host="$1" port="$2" user="$3"
  MYSQL_CMD=(mysql -h"$host" -P"$port" -u"$user" --connect-timeout=5)
}

# mysql_can_connect <password>
mysql_can_connect() {
  MYSQL_PWD="$1" "${MYSQL_CMD[@]}" -e "SELECT 1" >/dev/null 2>&1
}

# mysql_reset_db <password> <db>
mysql_reset_db() {
  local pass="$1" db="$2"
  MYSQL_PWD="$pass" "${MYSQL_CMD[@]}" \
    -e "DROP DATABASE IF EXISTS \`${db}\`; CREATE DATABASE \`${db}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;"
}

# mysql_query <password> <db> <sql>
mysql_query() {
  MYSQL_PWD="$1" "${MYSQL_CMD[@]}" -N -B "$2" -e "$3"
}
