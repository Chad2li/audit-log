#!/usr/bin/env bash
# 功能测试：纯 DB（表级）规则——DB 条件解析、候选排序、逐行事件、include/ignore/targetKeys、properties 表规则。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-core -am test \
  -Dtest='DbRuleMatcherTest,TableAuditEngineTest,RuleConfigParserTest' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-config-annotation -am test \
  -Dtest='PropertiesAuditConfigSourceTest' \
  -DfailIfNoTests=false
