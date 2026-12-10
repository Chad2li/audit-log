#!/usr/bin/env bash
# 发布到 Maven Central（Central Publishing Portal）。
# 用法：GPG_PASSPHRASE=****** bash deploy.sh
set -euo pipefail
cd "$(dirname "$0")"

if [ -z "${GPG_PASSPHRASE:-}" ]; then
  echo "GPG_PASSPHRASE is required (GPG passphrase for the signing key)" >&2
  exit 1
fi

# 某些环境把 SSL_CERT_FILE 设成了不存在的字面量，会让所有 HTTPS 请求失败
if [ -n "${SSL_CERT_FILE:-}" ] && [ ! -f "${SSL_CERT_FILE}" ]; then
  unset SSL_CERT_FILE
fi

JAVA8_HOME="${JAVA8_HOME:-/Library/Java/JavaVirtualMachines/openlogic-openjdk-8.jdk/Contents/Home}"
if [ -x "${JAVA8_HOME}/bin/java" ]; then
  export JAVA_HOME="${JAVA8_HOME}"
fi

mvn --version
exec mvn -DskipTests clean deploy \
  -Dgpg.keyname=30BEC0AAC6F6AAED \
  -Dgpg.passphrase="${GPG_PASSPHRASE}"
