#!/usr/bin/env bash
# 功能测试：METHOD+DB 混合、租户/优先级、事务回滚、异常、清理器、yml 表规则增删改等演示集成场景。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-demo -am test \
  -Dtest='FullScenarioTest,AuditIntegrationTest' \
  -DfailIfNoTests=false
