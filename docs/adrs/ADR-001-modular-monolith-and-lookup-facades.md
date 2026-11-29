# ADR-001: Monolito modular con fachadas de consulta (lookup facades)

- **Estado:** Aceptada
- **Fecha:** 2026-11-28
- **Secciones de la rúbrica:** 3.1 (arquitectura y diseño)

## Contexto

La plataforma gestiona servicios, horarios, reservas, recursos físicos, categorías y
notificaciones. La construye un equipo pequeño dentro de un semestre académico y se despliega
como un único servicio en Render (plan gratuito, 512 MB) contra una única base de datos Neon
PostgreSQL. Las reglas de negocio más delicadas (por ejemplo la creación de una reserva sin
sobreocupación) necesitan transacciones que abarcan datos de varios dominios: servicio,
horario, bloqueos, recurso, aforo y notificación.

## Decisión

Se adopta un **monolito modular**: una sola aplicación Spring Boot y un solo despliegue, con un
paquete por dominio bajo `com.udea.service_platform.modules`:

`users`, `services`, `reservations`, `resources`, `categories`, `notifications` y `core`
(aspectos transversales: seguridad, filtros, errores, OpenAPI).

Cada módulo mantiene su propia capa `controller`, `service`, `repository`, `model`, `dto` y
`mapper`. **Un módulo no usa los repositorios ni las entidades de otro**. Cuando necesita datos
ajenos usa una **fachada de consulta** (interfaz `*LookupService` o similar) que devuelve
objetos de valor pequeños:

| Fachada | Módulo que la implementa | Quién la usa |
|---|---|---|
| `ClientLookupService`, `AccountLookupService`, `ContactLookupService` | `users` | `reservations` |
| `ServiceLookupService`, `ScheduleLookupService` | `services` | `reservations` |
| `CategoriaLookupService` | `categories` | `services` |
| `ResourceLookupService` | `resources` | `services` |
| `ReservaLookupService`, `ReservaService` | `reservations` | `users` |
| `NotificationService` | `notifications` | `reservations` |

Para evitar dependencias circulares entre módulos se usa **inversión de dependencia**: la
interfaz la define el módulo que la necesita y la implementa el módulo que posee los datos.
Ejemplos: `AforoChangeGuard` (definida en `services`, implementada en `reservations`),
`ResourceReservationGuard` (definida en `resources`, implementada en `reservations`) y
`LinkedServicesProvider` (definida en `resources`, implementada en `services`).

Los efectos secundarios entre módulos usan eventos de Spring dentro del mismo proceso:
`ReservaEstadoCambiadoEvent` (se procesa tras el commit para notificar) y
`ReservaReprogramadaEvent` (antes del commit, para que forme parte de la transacción).

## Alternativas consideradas

| Alternativa | Motivo de descarte |
|---|---|
| **Microservicios** | Costo operativo desproporcionado: varios despliegues, red entre servicios, transacciones distribuidas y varias bases; el plan gratuito de Render (512 MB) no lo soporta. |
| **Monolito en capas sin fronteras de dominio** | Es lo más rápido al inicio, pero acopla repositorios y entidades de todos los dominios y dificulta evolucionar o extraer un módulo después. |
| **Spring Modulith / ArchUnit desde el inicio** | Aporta verificación automática de las fronteras, pero añade dependencias y curva de aprendizaje. Queda como mejora futura. |

## Consecuencias

**Positivas**

- Un solo artefacto, una sola imagen Docker y un solo conjunto de logs y métricas: cabe en 512 MB.
- Las operaciones críticas son transaccionales de punta a punta (por ejemplo, reserva con bloqueo
  `SELECT ... FOR UPDATE` del servicio y de los recursos) sin sagas ni compensaciones.
- Las fachadas dejan claro qué datos comparte cada módulo y facilitan pruebas con dobles.
- Si un módulo debiera extraerse a un servicio propio, las fachadas ya son su contrato.

**Negativas y riesgos**

- Las fronteras se respetan por convención, no por el compilador. Existe una dependencia
  bidireccional entre `users` y `reservations` (mediada por interfaces) que hay que vigilar.
- Un único proceso: un fallo o un pico de carga afecta a toda la API, y no se puede escalar un
  dominio por separado.
- **Mitigación sugerida:** añadir pruebas de arquitectura (ArchUnit o Spring Modulith) que
  prohíban importar `repository` y `model` de otro módulo.

## Evidencia

- Estructura de paquetes: `src/main/java/com/udea/service_platform/modules/`
- Diagramas: [c4-architecture.md](../c4-architecture.md) (nivel 3)
- Concurrencia: `ServiceRepository.findByIdForUpdate`, `ReservationResourceLock`
