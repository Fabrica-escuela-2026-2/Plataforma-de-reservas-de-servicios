#!/usr/bin/env bash
# Genera trafico de demostracion contra la API para que los paneles de Grafana tengan datos:
# respuestas 2xx, 4xx (sin token, cuerpo invalido, ruta inexistente) y algo de latencia.
#
# Uso:  ./observability/generate-traffic.sh [URL_BASE] [REPETICIONES]
#   ej: ./observability/generate-traffic.sh http://localhost:8080 60
set -u

BASE="${1:-http://localhost:8080}"
N="${2:-60}"

echo "Generando trafico contra ${BASE} (${N} rondas)..."
for i in $(seq 1 "$N"); do
  curl -s -o /dev/null "${BASE}/api/services"                        # 200 catalogo publico
  curl -s -o /dev/null "${BASE}/api/roles"                           # 200 publico
  curl -s -o /dev/null "${BASE}/actuator/health"                     # 200 health
  curl -s -o /dev/null "${BASE}/api/categories"                      # 401 sin token
  curl -s -o /dev/null "${BASE}/api/reservations/mine"               # 401 sin token
  curl -s -o /dev/null -X POST "${BASE}/api/auth/login" \
       -H 'Content-Type: application/json' \
       -d '{"correo":"no-existe@test.com","password":"incorrecta"}'  # 401 credenciales invalidas
  curl -s -o /dev/null -X POST "${BASE}/api/users/register" \
       -H 'Content-Type: application/json' -d '{}'                   # 400 validacion
  curl -s -o /dev/null -H 'X-API-Version: 99' "${BASE}/api/services" # 400 (solo si ya esta ApiVersionFilter)
  sleep 0.3
done
echo "Listo. Revise el dashboard en http://localhost:3001"
