#!/usr/bin/env bash
# 功能测试：METHOD+DB 混合、租户/优先级、事务回滚、异常、清理器、yml 表规则增删改等演示集成场景。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-demo -Dtest='FullScenarioTest,AuditIntegrationTest' -DfailIfNoTests=false
