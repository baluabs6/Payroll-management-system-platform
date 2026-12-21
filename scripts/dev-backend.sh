#!/usr/bin/env bash
# Backend only, no UI, no Docker for the services: starts the infrastructure in Docker and the five services as
# local Java processes with the "dev" profile.   Usage: scripts/dev-backend.sh start|stop|status
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .run/logs
MODULES=(employee-service payroll-service notification-service ai-service api-gateway)

case "${1:-start}" in
  start)
    docker compose up -d --wait postgres mongodb redis kafka
    mvn -q -B -DskipTests package
    for m in "${MODULES[@]}"; do
      jar=$(ls "$m"/target/"$m"-*.jar | grep -v original | head -1)
      echo "starting $m"
      SPRING_PROFILES_ACTIVE=dev SPRING_CLOUD_CONFIG_ENABLED=false SPRING_CLOUD_KUBERNETES_ENABLED=false \
        nohup java -jar "$jar" > ".run/logs/$m.log" 2>&1 &
      echo $! > ".run/$m.pid"
    done
    echo "Started. API gateway: http://localhost:8080   logs: .run/logs/   try: scripts/smoke-test.sh"
    ;;
  stop)
    for m in "${MODULES[@]}"; do
      [ -f ".run/$m.pid" ] && kill "$(cat ".run/$m.pid")" 2>/dev/null && echo "stopped $m" || true
      rm -f ".run/$m.pid"
    done
    ;;
  status)
    for m in "${MODULES[@]}"; do
      if [ -f ".run/$m.pid" ] && kill -0 "$(cat ".run/$m.pid")" 2>/dev/null; then echo "$m running"; else echo "$m stopped"; fi
    done
    ;;
  *) echo "usage: $0 start|stop|status"; exit 1 ;;
esac
