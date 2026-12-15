#!/usr/bin/env bash
# 第三步投递可靠性：队列超时/死信、死信轮转、独立事务。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-core -Dtest='AsyncAuditDispatcherTest,DeadLetterHandlerTest,DirectAuditDispatcherTest' -DfailIfNoTests=false
mvn_test audit-log-storage-db -Dtest='JdbcAuditStoreTest' -DfailIfNoTests=false
