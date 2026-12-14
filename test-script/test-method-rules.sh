#!/usr/bin/env bash
# 功能测试：纯 METHOD（业务代码）规则——配置解析、后置 condition、SpEL 采集/渲染、注解与 properties 配置源。
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -o -q -pl audit-log-core -am test \
  -Dtest='AuditEngineTest,CollectEngineTest,RuleConfigParserTest,RuleMatcherTest,AuditMethodInterceptorTest' \
  -DfailIfNoTests=false
mvn -o -q -pl audit-log-config-annotation -am test \
  -Dtest='AnnotationAuditConfigSourceTest,PropertiesAuditConfigSourceTest' \
  -DfailIfNoTests=false
