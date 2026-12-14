#!/usr/bin/env bash
# 功能测试：MyBatis 表级拦截器——SQL 安全形态、前后镜像、diff、生成键、比较器、Batch 跳过与失败隔离。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-intercept-mybatis -am test \
  -Dtest='MybatisDbChangeInterceptorTest,SqlSupportTest' \
  -DfailIfNoTests=false
