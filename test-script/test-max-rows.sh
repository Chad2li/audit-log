#!/usr/bin/env bash
# 功能测试：maxRows 上限保留 N 条 + 单条超限事件（单元与 demo 集成）。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-core -am test \
  -Dtest='TableAuditEngineTest#maxRowsKeepsFirstRowsAndEmitsSingleOverflowEvent+noOverflowWhenConditionFiltersAndNoCandidateFillsQuota' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-intercept-mybatis -am test \
  -Dtest='MybatisDbChangeInterceptorTest#includeIgnoreAndMaxRowsKeepFirstRowAndEmitOverflow+rowsAtMaxRowsBoundaryAreAllRecordedWithoutOverflow' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-demo -am test \
  -Dtest='FullScenarioTest#ymlTableRuleKeepsMaxRowsAndWritesOverflowEvent' \
  -DfailIfNoTests=false
