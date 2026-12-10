#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-intercept-mybatis -am test
