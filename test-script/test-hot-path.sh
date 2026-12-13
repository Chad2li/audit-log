#!/usr/bin/env bash
# 第二步热路径：快照编译、候选缓存、稳定 revision。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-core -am test \
  -Dtest='RuleMatcherCacheTest,SnapshotManagerTest,RuleMatcherTest' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-config-annotation -am test \
  -Dtest='AnnotationAuditConfigSourceTest' \
  -DfailIfNoTests=false
