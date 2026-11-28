#!/usr/bin/env bash
# WSL2 + Docker Desktop: "host.docker.internal" apunta a Windows, no a Ubuntu, asi que
# Prometheus no alcanza la app que corre con ./gradlew bootRun dentro de WSL.
# Este script apunta Prometheus a la IP actual de WSL (cambia en cada reinicio) y levanta
# Prometheus + Grafana. Requiere que la app ya este corriendo en el puerto 8080.
#
# Uso:  ./observability/start-wsl.sh
set -euo pipefail

cd "$(dirname "$0")/.."

WSL_IP="$(hostname -I | awk '{print $1}')"
echo "IP de WSL: ${WSL_IP}"

# prometheus-wsl.yml es local (esta en .gitignore): cambia con la IP de cada sesion.
sed "s/host.docker.internal/${WSL_IP}/" observability/prometheus/prometheus-host.yml \
  > observability/prometheus/prometheus-wsl.yml

PROMETHEUS_CONFIG=prometheus-wsl.yml docker compose --profile observability up prometheus grafana
