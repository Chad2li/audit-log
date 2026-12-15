#!/usr/bin/env bash
# 第二步热路径：快照编译、候选缓存、稳定 revision。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-core -Dtest='RuleMatcherCacheTest,SnapshotManagerTest,RuleMatcherTest,MethodInfoTest' -DfailIfNoTests=false
mvn_test audit-log-config-annotation -Dtest='AnnotationAuditConfigSourceTest' -DfailIfNoTests=false
