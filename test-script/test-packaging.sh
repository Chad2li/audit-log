#!/usr/bin/env bash
# 打包边界检查：各模块自带自动配置注册文件、starter 不携带存储实现、自动配置拆分为模块归属。
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd_repo_root

MODULES="audit-log-autoconfigure,audit-log-config-annotation,audit-log-config-db,audit-log-intercept-mybatis,audit-log-storage-db,audit-log-storage-es,audit-log-storage-es7,audit-log-storage-es8,audit-log-spring-boot-starter,audit-log-spring-boot3-starter"
mvn -o -q -pl "$MODULES" -am clean package -DskipTests -Dmaven.javadoc.skip=true

IMPORTS="META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports"

jar_of() {
  local module="$1"
  ls -t "$module"/target/"$module"-*.jar | grep -Ev 'sources|javadoc' | head -1
}

assert_imports() {
  local module="$1"
  shift
  local jar
  jar="$(jar_of "$module")"
  local list content
  list="$(unzip -l "$jar")"
  if ! printf '%s' "$list" | grep -q "$IMPORTS"; then
    echo "ERROR: $jar does not contain $IMPORTS" >&2
    exit 1
  fi
  content="$(unzip -p "$jar" "$IMPORTS")"
  local cls
  for cls in "$@"; do
    if ! printf '%s' "$content" | grep -q "$cls"; then
      echo "ERROR: $module imports file is missing $cls" >&2
      exit 1
    fi
  done
}

assert_imports audit-log-autoconfigure \
  AuditCoreAutoConfiguration AuditAdvisorAutoConfiguration \
  AuditJdbcConfigMissingAutoConfiguration AuditStorageAutoConfiguration
assert_imports audit-log-config-annotation AuditAnnotationAutoConfiguration
assert_imports audit-log-config-db JdbcAuditConfigAutoConfiguration
assert_imports audit-log-intercept-mybatis MybatisAuditAutoConfiguration
assert_imports audit-log-storage-db JdbcAuditStorageAutoConfiguration
assert_imports audit-log-storage-es EsAuditStorageAutoConfiguration
assert_imports audit-log-storage-es7 Es7AuditClientAutoConfiguration
assert_imports audit-log-storage-es8 Es8AuditClientAutoConfiguration

AUTOCONFIG_JAR="$(jar_of audit-log-autoconfigure)"
AUTOCONFIG_LIST="$(unzip -l "$AUTOCONFIG_JAR")"
for old in config/annotation/AnnotationAuditConfigSource config/db/JdbcAuditConfigSource \
           storage/db/JdbcAuditStore storage/es/EsAuditStore intercept/mybatis/MybatisDbChangeInterceptor; do
  if printf '%s' "$AUTOCONFIG_LIST" | grep -q "$old"; then
    echo "ERROR: autoconfigure still bundles plugin class $old" >&2
    exit 1
  fi
done

for starter in audit-log-spring-boot-starter audit-log-spring-boot3-starter; do
  JAR="$(jar_of "$starter")"
  JAR_LIST="$(unzip -l "$JAR")"
  if printf '%s' "$JAR_LIST" | grep -Eq 'spring\.factories|AutoConfiguration\.imports'; then
    echo "ERROR: $JAR carries its own auto-configuration registration" >&2
    exit 1
  fi
  if printf '%s' "$JAR_LIST" | grep -Eq "storage/(db|es)"; then
    echo "ERROR: $JAR bundles a storage implementation" >&2
    exit 1
  fi
done

TREE="$(mvn -o -q -pl audit-log-spring-boot-starter dependency:tree \
  -Dincludes='io.github.chad2li:audit-log-storage-*' 2>&1 || true)"
if printf '%s' "$TREE" | grep -q "audit-log-storage"; then
  echo "ERROR: boot2 starter pulls a storage module transitively:" >&2
  printf '%s\n' "$TREE" >&2
  exit 1
fi

TREE3="$(mvn -o -q -pl audit-log-spring-boot3-starter dependency:tree \
  -Dincludes='io.github.chad2li:audit-log-storage-*' 2>&1 || true)"
if printf '%s' "$TREE3" | grep -q "audit-log-storage"; then
  echo "ERROR: boot3 starter pulls a storage module transitively:" >&2
  printf '%s\n' "$TREE3" >&2
  exit 1
fi

echo "packaging boundaries OK"
