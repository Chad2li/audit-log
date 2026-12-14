#!/usr/bin/env bash
# 真实 Elasticsearch 集成测试：探测服务端主版本，运行对应模块的集成测试。
# 默认依次探测 127.0.0.1:9200 与 127.0.0.1:9201（ES7/ES8 可同时运行）；
# 设置 AUDIT_ES_HOST / AUDIT_ES_PORT 时只测试指定地址。
# 无可用 ES 时返回 77（SKIP）。
set -uo pipefail
cd "$(dirname "$0")/.."

HOST="${AUDIT_ES_HOST:-127.0.0.1}"
if [ -n "${AUDIT_ES_PORT:-}" ]; then
  PORTS=("$AUDIT_ES_PORT")
else
  PORTS=(9200 9201)
fi

tested=0
failed=0

for PORT in "${PORTS[@]}"; do
  BASE="http://${HOST}:${PORT}"
  INFO="$(curl -fsS -m 3 "$BASE/" 2>/dev/null)" || {
    printf 'SKIP es at %s: cannot reach\n' "$BASE"
    continue
  }
  VERSION="$(printf '%s' "$INFO" | sed -n 's/.*"number"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1)"
  if [ -z "$VERSION" ]; then
    printf 'SKIP es at %s: response has no version.number\n' "$BASE"
    continue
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
      printf 'SKIP es at %s: unsupported server version %s\n' "$BASE" "$VERSION"
      continue
      ;;
  esac

  REPORT="${MODULE}/target/surefire-reports/TEST-io.github.chad2li.audit.storage.${PKG}.${TEST}.xml"
  rm -f "$REPORT"

  echo "Elasticsearch ${VERSION} at ${BASE}: running ${TEST}"
  if ! mvn -o -q -pl "$MODULE" -am test \
      -Dtest="$TEST" \
      -DfailIfNoTests=false \
      -Daudit.test.es.uri="$BASE"; then
    failed=$((failed + 1))
    continue
  fi
  tested=$((tested + 1))
  if [ ! -f "$REPORT" ] || ! grep -Eq 'tests="[1-9][0-9]*"' "$REPORT"; then
    echo "ERROR: ${TEST} did not run; refusing a 0-test success" >&2
    failed=$((failed + 1))
  fi
done

if [ "$failed" -ne 0 ]; then
  echo "ES integration failures: $failed" >&2
  exit 1
fi
if [ "$tested" -eq 0 ]; then
  echo "SKIP es integration: no supported Elasticsearch reachable"
  exit 77
fi
echo "ES integration passed for $tested cluster(s)"
