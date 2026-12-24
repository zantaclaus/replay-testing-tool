#!/usr/bin/env bash
# Builds the tool's image and starts the playground, then waits until every service is healthy.
# A host port that another program holds stops the start here, with its number, before anything is built.
# Run again over a healthy stack, it rebuilds the image from the cache and recreates a container only when the image
# or the compose file changed.
set -euo pipefail
cd "$(dirname "$0")/.."

docker info >/dev/null 2>&1 || {
  echo "Docker is not running. Start it (colima start, or Docker Desktop) and try again." >&2
  exit 1
}

tool_1_port="${TOOL_1_PORT:-8081}"
tool_2_port="${TOOL_2_PORT:-8082}"
minio_port="${MINIO_PORT:-9000}"
minio_console_port="${MINIO_CONSOLE_PORT:-9001}"
registry_port="${REGISTRY_PORT:-5050}"
mysql_port="${MYSQL_PORT:-3306}"

listening() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

taken=()
while read -r service port; do
  # A port our own running service holds is not taken: the stack is started again over itself.
  if [ -z "$(docker compose ps --quiet --status running "$service")" ] && listening "$port"; then
    taken+=("$port ($service)")
  fi
done <<PORTS
tool-1 $tool_1_port
tool-2 $tool_2_port
minio $minio_port
minio $minio_console_port
registry $registry_port
mysql $mysql_port
PORTS

if [ "${#taken[@]}" -gt 0 ]; then
  echo "These ports are held by another program: ${taken[*]}." >&2
  echo "Stop that program, or name another port (TOOL_1_PORT, TOOL_2_PORT, MINIO_PORT, MINIO_CONSOLE_PORT," >&2
  echo "REGISTRY_PORT, MYSQL_PORT), and try again." >&2
  exit 1
fi

docker compose up --build --detach --wait --wait-timeout 300 || {
  docker compose ps --all >&2
  echo "The playground did not become healthy. Read the service's log: docker compose logs <service>" >&2
  exit 1
}

cat <<READY

The playground is up.
  Replay Tool    http://localhost:$tool_1_port and http://localhost:$tool_2_port
  MinIO console  http://localhost:$minio_console_port   (playground-root / playground-root-secret)
  Registry       http://localhost:$registry_port
  MySQL          localhost:$mysql_port
READY
