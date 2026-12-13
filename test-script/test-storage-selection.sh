#!/usr/bin/env bash
# 存储与清理器按依赖唯一选择的回归测试。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-autoconfigure -am test \
  -Dtest='AuditStoreSelectionTest,AuditCleanerSelectionTest' \
  -DfailIfNoTests=false
