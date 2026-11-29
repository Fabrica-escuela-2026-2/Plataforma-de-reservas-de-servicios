# ADR-004: Contenedorización y observabilidad local con Prometheus y Grafana

- **Estado:** Aceptada
- **Fecha:** 2026-11-28
- **Secciones de la rúbrica:** 3.3 (contenedores, orquestación y observabilidad)

## Contexto

La API se despliega en Render (plan gratuito, 512 MB de RAM) contra Neon PostgreSQL. El
Sprint 3 exige contenedores, orquestación cuando aplique y observabilidad con
Prometheus y Grafana. Las estaciones de desarrollo tienen recursos limitados y `./gradlew test`
debe seguir ejecutándose sin Docker (usa PostgreSQL embebido).

## Decisión

### Contenedor de la API (`Dockerfile`)

- Construcción multietapa: `eclipse-temurin:21-jdk-alpine` compila solo el `bootJar` y
  `eclipse-temurin:21-jre-alpine` ejecuta (con `build` Gradle producía además un `-plain.jar` y el
  `COPY` con comodín podía apuntar a dos archivos).
- Usuario sin privilegios (`spring`), no root.
- `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75.0`: el heap se limita al 75 % de la memoria del contenedor.
- `HEALTHCHECK` sobre `/actuator/health` (público); `render.yaml` declara el mismo
  `healthCheckPath`.
- `.dockerignore` excluye `build/`, `.git/`, `.env*`, `observability/` y `docs/`.

### Orquestación local (`docker-compose.yml`)

| Servicio | Perfil | Límite de memoria |
|---|---|---|
| `app` (API) | por defecto | 512 MB |
| `postgres` (`postgres:15-alpine`) | por defecto | 384 MB |
| `prometheus` | `observability` | 256 MB |
| `grafana` | `observability` | 256 MB |

Las credenciales salen de variables de entorno (archivo `.env`, ignorado por git); no hay
contraseñas en el compose. Prometheus y Grafana solo arrancan con `--profile observability`.

### Observabilidad

- **Métricas:** Micrometer con `micrometer-registry-prometheus`, expuestas en `/actuator/prometheus`.
  Se publican buckets SLO de `http.server.requests` (50 ms a 5 s) para calcular el percentil 95
  con `histogram_quantile`.
- **Dashboard** (`observability/grafana/dashboards/service-platform.json`, aprovisionado
  automáticamente): peticiones por segundo, latencia p95, errores 4xx/5xx, memoria JVM y pool
  HikariCP, entre otros.
- **Logs y correlación:** `TraceIdFilter` asigna un `traceId` por petición (cabecera
  `X-Trace-Id`, MDC y payload de error). Con el perfil `json-logs` los logs salen en JSON
  estructurado con ese identificador.
- **Protección:** `/actuator/prometheus` exige `X-Metrics-Token` cuando `METRICS_TOKEN` está
  definido; `render.yaml` genera ese valor.

## Alternativas consideradas

| Alternativa | Motivo de descarte |
|---|---|
| Prometheus y Grafana desplegados en Render | No caben junto a la API en 512 MB. |
| Kubernetes / Swarm | Orquestación desproporcionada para un único servicio; el requisito es "cuando aplique". |
| Grafana Cloud como scraper | Válido para producción (la API ya admite `X-Metrics-Token`), pero requiere una cuenta externa; se deja como evolución. |
| Stack de logs (Loki/ELK) | Excede los recursos disponibles; los logs JSON dejan la puerta abierta a un colector. |

## Consecuencias

**Positivas**

- Producción conserva solo el contenedor de la API; la observabilidad no consume sus 512 MB.
- Cualquier miembro del equipo reproduce el stack con un comando; `./gradlew test` sigue sin Docker.
- Mediciones de referencia en el entorno local: Grafana ≈ 125 MiB y Prometheus ≈ 70 MiB, ambos por
  debajo de su límite de 256 MiB.

**Negativas y riesgos**

- En producción no hay un Prometheus propio: hace falta un scraper externo o Grafana Cloud para ver métricas allí.
- Las imágenes de Prometheus y Grafana usan la etiqueta `latest`; conviene fijar versiones para
  reproducibilidad.
- Grafana usa `admin/admin` por defecto (editable con `GRAFANA_ADMIN_PASSWORD`) y solo escucha en `127.0.0.1`.
- En WSL2 con Docker Desktop, `host.docker.internal` apunta a Windows y no a Ubuntu;
  `observability/start-wsl.sh` apunta Prometheus a la IP de WSL.
- El Render gratuito duerme el servicio tras inactividad: las métricas de una instancia dormida se reinician.

## Evidencia

- `Dockerfile`, `docker-compose.yml`, `render.yaml`, `.dockerignore`
- `observability/` (Prometheus, Grafana, `README.md`, `generate-traffic.sh`, `start-wsl.sh`)
- `core/filter/TraceIdFilter.java`, `src/main/resources/logback-spring.xml`
- Pruebas: `ObservabilityStackFilesTest`, `TraceIdObservabilityIntegrationTest`, `TraceIdFilterTest`,
  `MetricsTokenGuardIntegrationTest`
