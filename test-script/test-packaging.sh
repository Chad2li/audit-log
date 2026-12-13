#!/usr/bin/env bash
# 打包边界检查：自动配置注册文件、starter 不携带存储实现。
set -euo pipefail
cd "$(dirname "$0")/.."

MODULES="audit-log-autoconfigure,audit-log-spring-boot-starter,audit-log-spring-boot3-starter"
mvn -o -q -pl "$MODULES" -am clean package -DskipTests -Dmaven.javadoc.skip=true

AUTOCONFIG_JAR=$(ls -t audit-log-autoconfigure/target/audit-log-autoconfigure-*.jar \
  | grep -Ev 'sources|javadoc' | head -1)
IMPORTS="META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports"

AUTOCONFIG_LIST=$(unzip -l "$AUTOCONFIG_JAR")
if ! printf '%s' "$AUTOCONFIG_LIST" | grep -q "$IMPORTS"; then
  echo "ERROR: $AUTOCONFIG_JAR does not contain $IMPORTS" >&2
  exit 1
fi

CONTENT=$(unzip -p "$AUTOCONFIG_JAR" "$IMPORTS")
for cls in AuditCoreAutoConfiguration AuditAdvisorAutoConfiguration AuditAnnotationAutoConfiguration \
           AuditJdbcConfigAutoConfiguration AuditMybatisAutoConfiguration AuditStorageAutoConfiguration; do
  if ! printf '%s' "$CONTENT" | grep -q "$cls"; then
    echo "ERROR: imports file is missing $cls" >&2
    exit 1
  fi
done

for starter in audit-log-spring-boot-starter audit-log-spring-boot3-starter; do
  JAR=$(ls -t "$starter"/target/"$starter"-*.jar | grep -Ev 'sources|javadoc' | head -1)
  JAR_LIST=$(unzip -l "$JAR")
  if printf '%s' "$JAR_LIST" | grep -Eq 'META-INF/spring\.factories|AutoConfiguration\.imports'; then
    echo "ERROR: $JAR carries its own auto-configuration registration; it must live in audit-log-autoconfigure" >&2
    exit 1
  fi
  if printf '%s' "$JAR_LIST" | grep -Eq "storage/(db|es)"; then
    echo "ERROR: $JAR bundles a storage implementation" >&2
    exit 1
  fi
done

TREE=$(mvn -o -q -pl audit-log-spring-boot-starter dependency:tree \
  -Dincludes='io.github.chad2li:audit-log-storage-*' 2>&1 || true)
if printf '%s' "$TREE" | grep -q "audit-log-storage"; then
  echo "ERROR: boot2 starter pulls a storage module transitively:" >&2
  printf '%s\n' "$TREE" >&2
  exit 1
fi

TREE3=$(mvn -o -q -pl audit-log-spring-boot3-starter dependency:tree \
  -Dincludes='io.github.chad2li:audit-log-storage-*' 2>&1 || true)
if printf '%s' "$TREE3" | grep -q "audit-log-storage"; then
  echo "ERROR: boot3 starter pulls a storage module transitively:" >&2
  printf '%s\n' "$TREE3" >&2
  exit 1
fi

echo "packaging boundaries OK"
