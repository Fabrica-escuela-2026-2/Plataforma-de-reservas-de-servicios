# Observabilidad local: Prometheus + Grafana

Solo para desarrollo/demostración. **En Render no se despliegan** Prometheus ni Grafana
(el tier gratuito tiene 512 MB y ya lo ocupa la aplicación): allí solo corre el contenedor
de la API, que expone las métricas en `/actuator/prometheus`.

## Qué se monitorea

| Panel | Métrica Micrometer / Prometheus |
|---|---|
| Peticiones HTTP por segundo | `rate(http_server_requests_seconds_count[1m])` |
| Latencia p95 | `histogram_quantile(0.95, ...http_server_requests_seconds_bucket)` |
| Errores 4xx / 5xx | `http_server_requests_seconds_count{status=~"4.."}` / `"5.."` |
| Memoria JVM | `jvm_memory_used_bytes`, `jvm_memory_committed_bytes` |
| Conexiones HikariCP | `hikaricp_connections_active/idle/pending/max` |

## 1. Variables (archivo `.env`, ignorado por git)

Agregue al `.env` de la raíz (los nombres no chocan con los que ya usa Spring):

```
POSTGRES_PASSWORD=<una contraseña local>
JWT_SECRET=<secreto Base64, el mismo que usa la app>
# Opcionales
GRAFANA_ADMIN_PASSWORD=<por defecto: admin>
```

## 2. Opción A: todo en Docker (app + PostgreSQL + Prometheus + Grafana)

```bash
docker compose --profile observability up --build
```

## 3. Opción B: la app corre en el host (como siempre) y solo la observabilidad en Docker

```bash
./gradlew bootRun
# en otra terminal:
PROMETHEUS_CONFIG=prometheus-host.yml docker compose --profile observability up prometheus grafana
```

### Si usa WSL2 con Docker Desktop (Windows)

`host.docker.internal` apunta a Windows, no a Ubuntu, por lo que Prometheus mostraria el target `DOWN`
(`connection refused`). Use el script, que apunta Prometheus a la IP actual de WSL (cambia en cada reinicio):

```bash
./observability/start-wsl.sh
```

## 4. Verificar

| Qué | Dónde |
|---|---|
| Métricas crudas de la app | http://localhost:8080/actuator/prometheus |
| Prometheus → Status → Targets (debe decir `UP`) | http://localhost:9090/targets |
| Grafana (usuario `admin`) con el dashboard ya cargado (tarda ~30 s en arrancar) | http://localhost:3001 |

Para que los paneles tengan datos:

```bash
./observability/generate-traffic.sh http://localhost:8080 60
```

## 5. Validar la configuración sin levantar nada

```bash
POSTGRES_PASSWORD=x JWT_SECRET=eA== docker compose config
POSTGRES_PASSWORD=x JWT_SECRET=eA== docker compose --profile observability config
```

## Límites de memoria

App 512 MB (JVM con `-XX:MaxRAMPercentage=75.0`), PostgreSQL 384 MB, Prometheus 256 MB, Grafana 256 MB.
Prometheus y Grafana solo arrancan con `--profile observability`.

## Producción (Render)

`render.yaml` declara `METRICS_TOKEN` (generado) y `healthCheckPath: /actuator/health`. Con `METRICS_TOKEN`
definido, `/actuator/prometheus` solo responde si la petición lleva la cabecera `X-Metrics-Token` con ese valor,
de modo que un scraper externo (por ejemplo Grafana Cloud) puede consultarlo sin exponerlo al público.
