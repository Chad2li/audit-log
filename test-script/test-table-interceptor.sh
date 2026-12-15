#!/usr/bin/env bash
# 功能测试：MyBatis 表级拦截器——SQL 安全形态、前后镜像、diff、生成键、比较器、Batch 跳过与失败隔离。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-intercept-mybatis -Dtest='MybatisDbChangeInterceptorTest,SqlSupportTest' -DfailIfNoTests=false
