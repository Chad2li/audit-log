#!/usr/bin/env bash
# 功能测试：纯 DB（表级）规则——DB 条件解析、候选排序、逐行事件、include/ignore/targetKeys、properties 表规则。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-core -Dtest='DbRuleMatcherTest,TableAuditEngineTest,RuleConfigParserTest' -DfailIfNoTests=false
mvn_test audit-log-config-annotation -Dtest='PropertiesAuditConfigSourceTest' -DfailIfNoTests=false
