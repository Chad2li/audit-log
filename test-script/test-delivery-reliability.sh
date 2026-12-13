#!/usr/bin/env bash
# 第三步投递可靠性：队列超时/死信、死信轮转、独立事务。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-core -am test \
  -Dtest='AsyncAuditDispatcherTest,DeadLetterHandlerTest,DirectAuditDispatcherTest' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-storage-db -am test \
  -Dtest='JdbcAuditStoreTest' \
  -DfailIfNoTests=false
