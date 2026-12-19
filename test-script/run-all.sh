#!/usr/bin/env bash
set -uo pipefail
source "$(dirname "$0")/lib.sh"
cd "$(dirname "$0")"

scripts=(
  test-core.sh
  test-hot-path.sh
  test-delivery-reliability.sh
  test-config-annotation.sh
  test-config-db.sh
  test-storage-db.sh
  test-storage-es.sh
  test-storage-es7.sh
  test-storage-es8.sh
  test-autoconfigure.sh
  test-storage-selection.sh
  test-autoconfigure-slices.sh
  test-mybatis.sh
  test-jsqlparser5.sh
  test-method-rules.sh
  test-table-rules.sh
  test-table-interceptor.sh
  test-max-rows.sh
  test-mixed-scenarios.sh
  test-integration.sh
  test-packaging.sh
  test-es.sh
  test-es-index-strategy.sh
  test-real-mysql-edge.sh
  test-mysql.sh
)

failed=0
for script in "${scripts[@]}"; do
  printf '=== %s\n' "$script"
  if bash "$script"; then
    printf 'PASS %s\n' "$script"
  else
    rc=$?
    if [ "$rc" -eq 77 ]; then
      printf 'SKIP %s\n' "$script"
    else
      printf 'FAIL %s (exit %d)\n' "$script" "$rc"
      failed=$((failed + 1))
    fi
  fi
done

if [ "$failed" -ne 0 ]; then
  printf 'FAILED scripts: %d\n' "$failed"
  exit 1
fi
printf 'ALL SCRIPTS PASSED\n'
