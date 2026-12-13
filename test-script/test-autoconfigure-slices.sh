#!/usr/bin/env bash
# 自动配置切片测试：base-packages 条件、db 配置 fail-fast、MyBatis 类缺失、imports 清单。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-autoconfigure -am test \
  -Dtest='AuditAutoConfigurationSlicesTest' \
  -DfailIfNoTests=false
