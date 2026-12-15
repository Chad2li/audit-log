#!/usr/bin/env bash
# 功能测试：maxRows 上限保留 N 条 + 单条超限事件（单元与 demo 集成）。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-core -Dtest='TableAuditEngineTest#maxRowsKeepsFirstRowsAndEmitsSingleOverflowEvent+noOverflowWhenConditionFiltersAndNoCandidateFillsQuota' -DfailIfNoTests=false
mvn_test audit-log-intercept-mybatis -Dtest='MybatisDbChangeInterceptorTest#includeIgnoreAndMaxRowsKeepFirstRowAndEmitOverflow+rowsAtMaxRowsBoundaryAreAllRecordedWithoutOverflow' -DfailIfNoTests=false
mvn_test audit-log-demo -Dtest='FullScenarioTest#ymlTableRuleKeepsMaxRowsAndWritesOverflowEvent' -DfailIfNoTests=false
