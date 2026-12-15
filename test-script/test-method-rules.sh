#!/usr/bin/env bash
# 功能测试：纯 METHOD（业务代码）规则——配置解析、后置 condition、SpEL 采集/渲染、注解与 properties 配置源。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root
mvn_test audit-log-core -Dtest='AuditEngineTest,CollectEngineTest,RuleConfigParserTest,RuleMatcherTest,AuditMethodInterceptorTest' -DfailIfNoTests=false
mvn_test audit-log-config-annotation -Dtest='AnnotationAuditConfigSourceTest,PropertiesAuditConfigSourceTest' -DfailIfNoTests=false
