#!/usr/bin/env bash
# 主代码按 jsqlparser 4.6 编译，运行期换成 5.2 跑拦截器与 SqlSupport 测试
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -Pjsqlparser-5 -pl audit-log-intercept-mybatis -am test
