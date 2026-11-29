# Arquitectura de la Plataforma de Reservas de Servicios (modelo C4)

Documentación de arquitectura de `service-platform` en los cuatro niveles del modelo C4
(contexto, contenedores, componentes y despliegue). Los diagramas están en Mermaid y se
visualizan directamente en GitHub.

Decisiones relacionadas: [ADR-001](adrs/ADR-001-modular-monolith-and-lookup-facades.md),
[ADR-002](adrs/ADR-002-api-versioning-uniform-errors-and-additive-hateoas.md),
[ADR-003](adrs/ADR-003-stateless-jwt-refresh-revocation-and-abac-security.md),
[ADR-004](adrs/ADR-004-containerization-and-local-observability.md).

## Nivel 1: Contexto del sistema

Quién usa la plataforma y con qué sistemas externos se relaciona.

```mermaid
flowchart TB
    cliente["Cliente<br/>[Persona]<br/>Busca servicios, consulta<br/>disponibilidad y reserva"]
    proveedor["Proveedor<br/>[Persona]<br/>Publica servicios, horarios,<br/>bloqueos y recursos"]
    admin["Administrador<br/>[Persona]<br/>Supervisa recursos y categorías"]

    sistema["Plataforma de Reservas de Servicios<br/>[Sistema de software]<br/>Gestiona servicios, disponibilidad,<br/>reservas, recursos y notificaciones"]

    neon[("Neon PostgreSQL<br/>[Sistema externo]<br/>Base de datos administrada")]
    monitoreo["Prometheus y Grafana<br/>[Sistema externo, uso local]<br/>Métricas y dashboards"]

    cliente -->|"Reserva servicios"| sistema
    proveedor -->|"Administra su oferta"| sistema
    admin -->|"Consulta y administra"| sistema
    sistema -->|"Lee y escribe datos<br/>(JDBC sobre TLS)"| neon
    monitoreo -->|"Recoge métricas<br/>(HTTP)"| sistema

    classDef persona fill:#08427b,stroke:#052e56,color:#ffffff
    classDef interno fill:#1168bd,stroke:#0b4884,color:#ffffff
    classDef externo fill:#999999,stroke:#6b6b6b,color:#ffffff
    class cliente,proveedor,admin persona
    class sistema interno
    class neon,monitoreo externo
```

## Nivel 2: Contenedores

Unidades desplegables y cómo se comunican.

```mermaid
flowchart TB
    usuario["Usuario<br/>[Persona]<br/>Navegador web"]

    subgraph frontend["Hosting del frontend (Cloudflare / Vercel)"]
        astro["Aplicación web Astro<br/>[Contenedor: sitio web]<br/>Interfaz para clientes<br/>y proveedores"]
    end

    subgraph render["Render (plan gratuito, 512 MB)"]
        api["API REST Spring Boot<br/>[Contenedor: Java 21]<br/>Monolito modular, JWT,<br/>Swagger, /actuator"]
    end

    subgraph neonbox["Neon"]
        db[("PostgreSQL<br/>[Contenedor: base de datos]")]
    end

    subgraph local["Solo entorno local (docker compose --profile observability)"]
        prom["Prometheus<br/>[Contenedor, 256 MB]"]
        graf["Grafana<br/>[Contenedor, 256 MB]"]
    end

    usuario -->|"HTTPS"| astro
    astro -->|"HTTPS, JSON<br/>Authorization: Bearer JWT"| api
    api -->|"JDBC sobre TLS"| db
    prom -->|"GET /actuator/prometheus<br/>(X-Metrics-Token opcional)"| api
    graf -->|"PromQL"| prom

    classDef persona fill:#08427b,stroke:#052e56,color:#ffffff
    classDef cont fill:#1168bd,stroke:#0b4884,color:#ffffff
    classDef ext fill:#999999,stroke:#6b6b6b,color:#ffffff
    class usuario persona
    class astro,api,db cont
    class prom,graf ext
```

En Render solo corre la API: Prometheus y Grafana no se despliegan allí porque el plan
gratuito tiene 512 MB (ver [ADR-004](adrs/ADR-004-containerization-and-local-observability.md)).

## Nivel 3: Componentes de la API

Monolito modular con un paquete por dominio (`com.udea.service_platform.modules.*`). Los
módulos de negocio se comunican mediante interfaces de consulta (*lookup facades*), no
accediendo a repositorios ni entidades de otro módulo
([ADR-001](adrs/ADR-001-modular-monolith-and-lookup-facades.md)).

```mermaid
flowchart TB
    subgraph core["core: aspectos transversales"]
        direction TB
        filtros["TraceIdFilter, ApiVersionFilter<br/>(correlación y versionado)"]
        seguridad["SecurityConfig, JwtAuthenticationFilter,<br/>AuthSessionService, RefreshTokenStore,<br/>LoginAttemptStore"]
        errores["GlobalExceptionHandler<br/>(error uniforme aditivo)"]
        hateoas["PageLinksResponseAdvice<br/>(links en páginas)"]
        openapi["OpenApiConfig<br/>(Swagger / OpenAPI)"]
        obs["Actuator + Micrometer<br/>(/actuator/health, /actuator/prometheus)"]
    end

    subgraph negocio["Módulos de dominio"]
        users["users<br/>cuentas, perfiles, login"]
        services["services<br/>catálogo, horarios, bloqueos"]
        reservations["reservations<br/>reservas, disponibilidad, aforo"]
        resources["resources<br/>recursos físicos"]
        categories["categories<br/>categorías"]
        notifications["notifications<br/>notificaciones"]
    end

    db[("Neon PostgreSQL")]

    users -->|"ReservaService,<br/>ReservaLookupService"| reservations
    users -->|"ServiceAdministrationService"| services
    services -->|"CategoriaLookupService"| categories
    services -->|"ResourceLookupService"| resources
    reservations -->|"ClientLookupService,<br/>AccountLookupService,<br/>ContactLookupService"| users
    reservations -->|"ServiceLookupService,<br/>ScheduleLookupService"| services
    reservations -->|"NotificationService"| notifications

    services -. "implementa LinkedServicesProvider<br/>(definido en resources)" .-> resources
    reservations -. "implementa AforoChangeGuard<br/>(definido en services)" .-> services
    reservations -. "implementa ResourceReservationGuard<br/>(definido en resources)" .-> resources

    filtros --> seguridad
    seguridad --> negocio
    negocio --> errores
    negocio --> hateoas
    negocio --> db
    obs -. "métricas de HTTP, JVM y Hikari" .-> negocio
    openapi -. "documenta" .-> negocio

    classDef transversal fill:#6b4ea0,stroke:#46336b,color:#ffffff
    classDef dominio fill:#1168bd,stroke:#0b4884,color:#ffffff
    classDef dato fill:#999999,stroke:#6b6b6b,color:#ffffff
    class filtros,seguridad,errores,hateoas,openapi,obs transversal
    class users,services,reservations,resources,categories,notifications dominio
    class db dato
```

Las flechas punteadas de *implementa* son inversiones de dependencia: la interfaz vive en el
módulo que la necesita y la implementa el módulo que tiene los datos, para no crear
dependencias circulares entre entidades.

### Flujo de una petición

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente HTTP
    participant T as TraceIdFilter
    participant V as ApiVersionFilter
    participant J as JwtAuthenticationFilter
    participant K as Controlador y servicio
    participant E as GlobalExceptionHandler

    C->>T: Petición /api/**
    T->>T: Asigna traceId (MDC) y X-Trace-Id
    T->>V: continúa
    V->>V: X-API-Version (por defecto 1)
    alt Versión no soportada
        V-->>C: 400 UNSUPPORTED_API_VERSION
    else Versión válida
        V->>J: continúa
        J->>J: Valida firma, expiración y jti no revocado
        J->>K: Autentica (rol y cuenta activa)
        alt Error de negocio
            K->>E: Excepción
            E-->>C: error, message, errorCode, traceId, details
        else Éxito
            K-->>C: 200 (páginas con links)
        end
    end
```

## Nivel 4: Despliegue

```mermaid
flowchart LR
    subgraph dev["Estación del desarrollador (docker compose)"]
        direction TB
        devapp["app<br/>(límite 512 MB)"]
        devpg[("postgres:15-alpine<br/>(límite 384 MB)")]
        devprom["prometheus<br/>(perfil observability, 256 MB)"]
        devgraf["grafana<br/>(perfil observability, 256 MB)"]
        devapp --> devpg
        devprom --> devapp
        devgraf --> devprom
    end

    subgraph prod["Producción"]
        direction TB
        front["Astro<br/>Cloudflare / Vercel"]
        renderapp["Render: servicio web Docker<br/>(plan gratuito, 512 MB,<br/>healthCheckPath /actuator/health)"]
        neondb[("Neon PostgreSQL")]
        front -->|"HTTPS"| renderapp
        renderapp -->|"JDBC TLS"| neondb
    end

    ci["GitHub Actions<br/>(build, test, JaCoCo, SonarCloud)"]
    ci -. "valida cada PR" .-> prod
```

| Elemento | Entorno local | Producción |
|---|---|---|
| API | Contenedor `app` (compose) o `./gradlew bootRun` | Render, imagen Docker (`Dockerfile`, `render.yaml`) |
| Base de datos | PostgreSQL 15 en contenedor | Neon PostgreSQL |
| Métricas | Prometheus y Grafana (perfil `observability`) | `/actuator/prometheus` protegido con `X-Metrics-Token`, para un scraper externo |
| Pruebas | `./gradlew test` con PostgreSQL embebido (sin Docker) | GitHub Actions (SonarCloud) |
