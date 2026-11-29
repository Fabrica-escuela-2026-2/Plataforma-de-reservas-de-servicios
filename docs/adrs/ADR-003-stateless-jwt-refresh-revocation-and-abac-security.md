# ADR-003: JWT sin estado con refresh, revocación y bloqueo; autorización por atributos; alcance de MFA/OIDC

- **Estado:** Aceptada (MFA/OIDC aplazados, ver criterios de reconsideración)
- **Fecha:** 2026-11-28
- **Secciones de la rúbrica:** 3.4 (seguridad y aseguramiento mediante tokens)

## Contexto

La API es consumida por un frontend en otro origen y se despliega como un único contenedor en
Render. No se pueden hacer cambios de esquema de base de datos para esta etapa. Los datos que
maneja son cuentas, datos de contacto de clientes y proveedores, servicios y reservas;
**no almacena pagos, tarjetas ni datos de salud**. Antes de esta decisión existía autenticación
JWT básica, pero un token robado seguía siendo válido hasta expirar (24 h), no había cierre de
sesión real ni defensa contra intentos repetidos de adivinar contraseñas.

## Decisión

### 1. Autenticación: JWT sin estado

- Contraseñas con **BCrypt** (`PasswordEncoder`).
- Access token JWT firmado con HMAC (clave Base64 de al menos 256 bits, desde `JWT_SECRET`) con
  `sub` (correo), `id_usuario`, `rol`, `exp` y un **`jti` único** por token.
- `JwtAuthenticationFilter` valida firma y expiración, vuelve a leer al usuario en cada petición
  (una cuenta inactivada deja de autenticar de inmediato) y rechaza los `jti` revocados.
- Sesiones `STATELESS`, CSRF deshabilitado (no hay cookies de sesión; el token va en
  `Authorization: Bearer`) y **CORS con lista de orígenes explícita**, sin comodín (la aplicación
  no arranca si la lista está vacía o contiene `*`).

### 2. Refresh, revocación y bloqueo (en memoria, sin cambios de esquema)

| Mecanismo | Componente | Comportamiento |
|---|---|---|
| Refresh token | `RefreshTokenStore`, `AuthSessionService`, `POST /api/auth/refresh` | Token opaco aleatorio de 256 bits; solo se guarda su hash SHA-256; vigencia por defecto 168 h. **Rotación**: cada uso lo consume y entrega uno nuevo; reutilizar uno ya canjeado da 401 `INVALID_REFRESH_TOKEN`. Al renovar se vuelve a leer al usuario (respeta cambios de rol y cuentas inactivadas). |
| Revocación | `POST /api/auth/logout` | Revoca el `jti` del access token hasta su expiración natural (401 al reutilizarlo) y todos los refresh tokens del usuario. |
| Bloqueo por fuerza bruta | `LoginAttemptStore` | 5 intentos fallidos en 15 minutos bloquean ese correo 15 minutos: `429` con `Retry-After` y `errorCode = TOO_MANY_LOGIN_ATTEMPTS`. Cuenta también correos inexistentes, para no revelar qué cuentas existen. Un login correcto reinicia el contador. |
| Métricas | `SecurityConfig` | `/actuator/prometheus` exige la cabecera `X-Metrics-Token` cuando `METRICS_TOKEN` está definido (Render lo genera). `/actuator/health` es público. |

Los parámetros se ajustan con `app.security.*` en `application.properties`. `LoginResponse`
conserva `jwt` y agrega `refreshToken` (aditivo, ver [ADR-002](ADR-002-api-versioning-uniform-errors-and-additive-hateoas.md)).

### 3. Autorización por atributos (ABAC) sobre una base de roles

La decisión de acceso combina el rol con atributos del sujeto, del recurso y del contexto:

| Atributo | Dónde se aplica | Ejemplo |
|---|---|---|
| Rol (`ROLE_CLIENTE`, `ROLE_PROVEEDOR`, `ROLE_ADMIN`) | `SecurityConfig` (matchers) y `@PreAuthorize` | Solo `PROVEEDOR` crea servicios; solo `CLIENTE` agenda. |
| Estado de la cuenta | `UserDetailsImpl.isEnabled()` | Una cuenta inactiva no autentica ni renueva sesión. |
| Propiedad del recurso | Capa de servicio (`AccessDeniedException`) | Un proveedor solo modifica sus propios servicios y recursos. |
| Estado de la reserva y contexto temporal | `ReservaStatusTransitionPolicy`, `ReservaCancellationPolicy`, `ReservaReschedulePolicy` | Solo ciertas transiciones de estado; ventana de cancelación configurable. |

## MFA y OIDC: justificación basada en riesgo

La decisión es **no implementar MFA ni OIDC en esta etapa**, con la siguiente justificación:

| Amenaza | Control actual | Riesgo residual |
|---|---|---|
| Adivinar contraseñas / credential stuffing | BCrypt, bloqueo temporal por correo, mensaje de error genérico | Bajo-medio |
| Robo del access token | Expiración, `jti` revocable en logout, cuenta inactiva deja de autenticar | Medio (24 h de vigencia, ver mejoras) |
| Reutilización de un refresh token robado | Un solo uso con rotación; el logout los revoca | Bajo |
| Intercepción en tránsito | TLS en Render y Neon | Bajo |
| Acceso indebido a datos de otro proveedor | Verificación de propiedad en la capa de servicio | Bajo |
| Exposición de métricas | `X-Metrics-Token` | Bajo |

Razones del aplazamiento:

1. **Impacto bajo-medio de un compromiso:** no hay datos financieros ni sensibles de salud; la
   información más delicada son datos de contacto.
2. **Costo y alcance:** MFA exige enrolamiento, recuperación, un canal de entrega (correo, SMS o
   TOTP) y almacenamiento adicional por usuario, lo que choca con la restricción de no cambiar
   el esquema. OIDC exige un proveedor de identidad externo y reconfigurar el frontend.
3. **Recursos:** una instancia gratuita de 512 MB y un equipo académico.
4. Los controles implementados reducen los vectores más probables (fuerza bruta y token robado).

**Criterios para reconsiderar (cualquiera de ellos):** incorporar pagos o datos sensibles, abrir
la plataforma a usuarios reales en producción, exigencias regulatorias o de la organización, o
funciones administrativas de alto impacto. En ese caso, la ruta recomendada es delegar la
identidad en un proveedor OIDC (que ya trae MFA) y mantener esta API como servidor de recursos.

## Alternativas consideradas

| Alternativa | Motivo de descarte |
|---|---|
| Sesiones de servidor con cookie | Contradice la arquitectura sin estado y complica CORS con el frontend en otro origen. |
| Refresh tokens en base de datos | Sobrevive a reinicios, pero requiere cambios de esquema que no están permitidos en esta etapa. |
| Redis para el estado de sesión | Servicio adicional que no cabe en el plan gratuito. |
| Bloqueo por IP | Detrás del proxy de Render la IP es poco fiable y penaliza a usuarios legítimos tras una misma red. |
| JWT de vida muy corta sin refresh | Obligaría a iniciar sesión constantemente; el refresh permite acortar la vigencia sin esa fricción. |

## Consecuencias

**Positivas**

- El logout es efectivo de verdad; los refresh tokens robados quedan acotados por la rotación.
- Defensa en profundidad contra fuerza bruta sin enumerar usuarios.
- Cero cambios de esquema; el comportamiento del login y sus claves JSON se mantiene.

**Negativas y riesgos (compromisos aceptados)**

- **El estado es en memoria:** un reinicio (Render gratuito duerme el servicio) borra los refresh
  tokens y la lista de revocados; los usuarios deben iniciar sesión de nuevo y un token
  revocado vuelve a ser válido hasta expirar. Con más de una instancia haría falta un almacén
  compartido (base de datos o Redis).
- **El bloqueo por correo permite bloquear cuentas ajenas** durante 15 minutos (denegación de
  servicio dirigida). Se acepta frente al riesgo de fuerza bruta.
- **El logout cierra todos los dispositivos** del usuario.
- **El access token sigue durando 24 h** (`app.jwt.expiration-ms`) para no alterar el frontend.
  Cuando el frontend use `/api/auth/refresh` conviene reducirlo a 15-60 minutos.

## Evidencia

- `core/security/`: `JwtUtil`, `JwtAuthenticationFilter`, `AuthSessionService`,
  `RefreshTokenStore`, `LoginAttemptStore`, `UserDetailsImpl`
- `users/controller/AuthController.java`, `core/config/SecurityConfig.java`
- Pruebas: `JwtUtilTest`, `RefreshTokenStoreTest`, `LoginAttemptStoreTest`,
  `AuthSessionServiceTest`, `JwtAuthenticationFilterRevocationTest`, `AuthSessionIntegrationTest`,
  `MetricsTokenGuardIntegrationTest`, `CorsPreflightTest`, `SecurityConfigCorsTest`
