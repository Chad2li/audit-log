#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-storage-es7 -am test
