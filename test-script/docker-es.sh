#!/usr/bin/env bash
# 管理用于单元/集成/demo 测试验证的 Elasticsearch 7/8 单节点容器。
#
# 用法:
#   bash test-script/docker-es.sh start 7          # 启动 ES7，默认 127.0.0.1:9200
#   bash test-script/docker-es.sh start 8          # 启动 ES8，默认 127.0.0.1:9201
#   bash test-script/docker-es.sh stop 7|8|all
#   bash test-script/docker-es.sh restart 7|8
#   bash test-script/docker-es.sh status
#   bash test-script/docker-es.sh url 7|8          # 打印 http://127.0.0.1:<port>
#   bash test-script/docker-es.sh logs 7|8
#   bash test-script/docker-es.sh clean            # 删除所有本脚本创建的容器
#
# 环境变量:
#   ES7_IMAGE      默认 docker.elastic.co/elasticsearch/elasticsearch:7.17.29
#   ES8_IMAGE      默认 docker.elastic.co/elasticsearch/elasticsearch:8.19.26
#   ES7_PORT       默认 9200
#   ES8_PORT       默认 9201（与 ES7 同时运行时端口不能冲突）
#   ES_HEAP        默认 512m
#   ES_PLATFORM    可选，如 linux/amd64；默认使用宿主机架构
#   ES_WAIT_SECONDS 默认 120（启动等待秒数）
#
# 测试用法示例:
#   bash test-script/docker-es.sh start 7
#   mvn -o -q -pl audit-log-storage-es7 -am test \
#     -Daudit.test.es.uri="$(bash test-script/docker-es.sh url 7)"
#   bash test-script/docker-es.sh stop all
#
# 说明: 两个版本可同时运行；容器数据为匿名卷，stop/clean 时一并删除。
set -euo pipefail

ES7_IMAGE="${ES7_IMAGE:-docker.elastic.co/elasticsearch/elasticsearch:7.17.29}"
ES8_IMAGE="${ES8_IMAGE:-docker.elastic.co/elasticsearch/elasticsearch:8.19.26}"
ES7_PORT="${ES7_PORT:-9200}"
ES8_PORT="${ES8_PORT:-9201}"
ES_HEAP="${ES_HEAP:-512m}"
ES_WAIT_SECONDS="${ES_WAIT_SECONDS:-120}"
LABEL_FILTER="label=audit-log-test=true"

usage() {
  sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'
}

require_docker() {
  if ! command -v docker >/dev/null 2>&1; then
    echo "ERROR: docker not found in PATH" >&2
    exit 1
  fi
  if ! docker info >/dev/null 2>&1; then
    echo "ERROR: docker daemon is not reachable" >&2
    exit 1
  fi
}

require_version() {
  case "${1:-}" in
    7|8) ;;
    *) echo "ERROR: version must be 7 or 8" >&2; exit 2 ;;
  esac
}

container_for() {
  case "$1" in
    7) echo "audit-log-es7" ;;
    8) echo "audit-log-es8" ;;
    *) exit 2 ;;
  esac
}

image_for() {
  case "$1" in
    7) echo "$ES7_IMAGE" ;;
    8) echo "$ES8_IMAGE" ;;
    *) exit 2 ;;
  esac
}

port_for() {
  case "$1" in
    7) echo "$ES7_PORT" ;;
    8) echo "$ES8_PORT" ;;
    *) exit 2 ;;
  esac
}

container_running() {
  [ "$(docker inspect -f '{{.State.Running}}' "$1" 2>/dev/null || true)" = "true" ]
}

server_version() {
  curl -fsS -m 3 "http://127.0.0.1:$1/" 2>/dev/null \
    | sed -n 's/.*"number"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' \
    | head -n 1
}

wait_ready() {
  local version="$1" port="$2" name="$3"
  local deadline=$((SECONDS + ES_WAIT_SECONDS))
  while [ "$SECONDS" -lt "$deadline" ]; do
    if curl -fsS -m 3 \
      "http://127.0.0.1:${port}/_cluster/health?wait_for_status=yellow&timeout=1s" \
      >/dev/null 2>&1; then
      return 0
    fi
    if ! container_running "$name"; then
      echo "ERROR: container $name exited before becoming ready" >&2
      docker logs --tail 80 "$name" >&2 || true
      return 1
    fi
    sleep 1
  done

  echo "ERROR: timed out after ${ES_WAIT_SECONDS}s waiting for ES${version} at 127.0.0.1:${port}" >&2
  docker logs --tail 80 "$name" >&2 || true
  return 1
}

start() {
  local version="$1"
  require_version "$version"
  local name image port
  name="$(container_for "$version")"
  image="$(image_for "$version")"
  port="$(port_for "$version")"

  if container_running "$name"; then
    echo "ES${version} already running: $name"
  elif docker inspect "$name" >/dev/null 2>&1; then
    echo "Starting existing container: $name"
    docker start "$name" >/dev/null
  else
    if ! docker image inspect "$image" >/dev/null 2>&1; then
      echo "Pulling $image ..."
      docker pull "$image"
    fi

    local platform_args=()
    if [ -n "${ES_PLATFORM:-}" ]; then
      platform_args=(--platform "$ES_PLATFORM")
    fi

    echo "Creating container: $name"
    docker run -d --name "$name" \
      ${platform_args[@]+"${platform_args[@]}"} \
      --label audit-log-test=true \
      --label "audit-log-es-version=$version" \
      -p "127.0.0.1:${port}:9200" \
      -e discovery.type=single-node \
      -e xpack.security.enabled=false \
      -e xpack.security.http.ssl.enabled=false \
      -e xpack.ml.enabled=false \
      -e ingest.geoip.downloader.enabled=false \
      -e "ES_JAVA_OPTS=-Xms${ES_HEAP} -Xmx${ES_HEAP}" \
      "$image" >/dev/null
  fi

  echo "Waiting for ES${version} at 127.0.0.1:${port} ..."
  wait_ready "$version" "$port" "$name"

  local actual
  actual="$(server_version "$port")"
  echo "ES${version} ready: http://127.0.0.1:${port} (server ${actual:-unknown})"
  echo "export AUDIT_ES_HOST=127.0.0.1 AUDIT_ES_PORT=${port}"
}

stop() {
  local version="$1"
  if [ "$version" = "all" ]; then
    local names
    names="$(docker ps -aq --filter "$LABEL_FILTER")"
    if [ -n "$names" ]; then
      docker rm -f $names >/dev/null
    fi
    echo "Removed all audit-log test ES containers"
    return 0
  fi
  require_version "$version"
  local name
  name="$(container_for "$version")"
  if docker inspect "$name" >/dev/null 2>&1; then
    docker rm -f "$name" >/dev/null
    echo "Removed container: $name"
  else
    echo "Container not found: $name"
  fi
}

status() {
  docker ps -a --filter "$LABEL_FILTER" \
    --format 'table {{.Names}}\t{{.Image}}\t{{.Status}}\t{{.Ports}}'
  local version port
  for version in 7 8; do
    port="$(port_for "$version")"
    if container_running "$(container_for "$version")"; then
      echo "ES${version} URL: http://127.0.0.1:${port} (server $(server_version "$port" || true))"
    fi
  done
}

cmd="${1:-}"
case "$cmd" in
  start)
    require_docker
    start "${2:-}"
    ;;
  stop)
    require_docker
    stop "${2:-}"
    ;;
  restart)
    require_docker
    stop "${2:-}"
    start "${2:-}"
    ;;
  status)
    require_docker
    status
    ;;
  url)
    require_version "${2:-}"
    echo "http://127.0.0.1:$(port_for "$2")"
    ;;
  logs)
    require_docker
    require_version "${2:-}"
    docker logs --tail 100 "$(container_for "$2")"
    ;;
  clean)
    require_docker
    stop all
    ;;
  *)
    usage
    exit 2
    ;;
esac
