#!/usr/bin/env bash
# 真实 Elasticsearch 集成测试：探测服务端主版本，运行对应模块的集成测试。
# 默认连接 127.0.0.1:9200，可用 AUDIT_ES_HOST / AUDIT_ES_PORT 覆盖。
# 无 ES 时返回 77（SKIP）。
set -uo pipefail
cd "$(dirname "$0")/.."

HOST="${AUDIT_ES_HOST:-127.0.0.1}"
PORT="${AUDIT_ES_PORT:-9200}"
BASE="http://${HOST}:${PORT}"

INFO="$(curl -fsS -m 3 "$BASE/" 2>/dev/null)" || { echo "SKIP es integration: cannot reach $BASE"; exit 77; }
VERSION="$(printf '%s' "$INFO" | sed -n 's/.*"number"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1)"
if [ -z "$VERSION" ]; then
  echo "SKIP es integration: response from $BASE has no version.number"
  exit 77
fi
MAJOR="${VERSION%%.*}"

case "$MAJOR" in
  7)
    MODULE=audit-log-storage-es7
    TEST=Es7AuditClientIntegrationTest
    PKG=es7
    ;;
  8)
    MODULE=audit-log-storage-es8
    TEST=Es8AuditClientIntegrationTest
    PKG=es8
    ;;
  *)
    echo "SKIP es integration: unsupported server version $VERSION"
    exit 77
    ;;
esac

REPORT="${MODULE}/target/surefire-reports/TEST-io.github.chad2li.audit.storage.${PKG}.${TEST}.xml"
rm -f "$REPORT"

echo "Elasticsearch ${VERSION} at ${BASE}: running ${TEST}"
mvn -o -q -pl "$MODULE" -am test \
  -Dtest="$TEST" \
  -DfailIfNoTests=false \
  -Daudit.test.es.uri="$BASE"
status=$?
if [ "$status" -ne 0 ]; then
  exit "$status"
fi

if [ ! -f "$REPORT" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$REPORT"; then
  echo "ERROR: ${TEST} did not run; refusing a 0-test success" >&2
  exit 1
fi
