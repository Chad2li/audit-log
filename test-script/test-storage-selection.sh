#!/usr/bin/env bash
# 存储、公开 Provider SPI 与清理器按依赖唯一选择的回归测试。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-autoconfigure -Dtest='AuditStoreSelectionTest,AuditCleanerSelectionTest,AuditStorageProviderTest' -DfailIfNoTests=false
