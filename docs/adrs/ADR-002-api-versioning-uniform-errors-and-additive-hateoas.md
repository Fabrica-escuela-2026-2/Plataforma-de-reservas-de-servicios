# ADR-002: Versionado por cabecera, errores uniformes y HATEOAS aditivo

- **Estado:** Aceptada
- **Fecha:** 2026-11-28
- **Secciones de la rúbrica:** 3.1 (diseño de API) y 3.3 (documentación)

## Contexto

La API REST la consume un frontend Astro independiente que ya está en uso y cuyas pruebas y
código dependen de la forma exacta del JSON: las claves de error `error`, `message` y `fields`,
las claves de paginación `content`, `totalElements`, `number`, `size` y `totalPages`, y la clave
`jwt` del login. Hacía falta evolucionar el contrato (versionado, trazabilidad de errores,
navegación en páginas, documentación) **sin romper a ningún cliente existente**.

## Decisión

### 1. Versionado por cabecera `X-API-Version`

- `ApiVersionFilter` lee `X-API-Version`; si falta o está vacía asume la versión `1`.
- Devuelve la versión resuelta en **cada** respuesta.
- Una versión no soportada se rechaza con `400` y `errorCode = UNSUPPORTED_API_VERSION`.
- Las rutas `/api/**` no cambian; la versión viaja en la cabecera, no en la URL.
- **Política de obsolescencia:** una versión marcada como obsoleta
  (`app.api.deprecated-versions`) responde con `Deprecation: true` y, si se configura una fecha
  (`app.api.sunset`), `Sunset: <fecha HTTP>`. Se anuncia antes de retirar.
- La cabecera es visible y probable en Swagger UI: `OpenApiConfig` la inyecta como parámetro
  opcional (valor por defecto `1`) en cada operación.

### 2. Contrato de error uniforme y solo aditivo

`GlobalExceptionHandler` responde siempre con:

```json
{ "error": "…", "message": "…", "errorCode": "…", "traceId": "…", "details": null, "fields": {} }
```

- `error`, `message` y `fields` son **históricas y no se renombran ni eliminan**.
- `errorCode` (código estable), `traceId` (igual a la cabecera `X-Trace-Id` y a los logs) y
  `details` son **aditivas**.
- `ErrorContractLockTest` protege las claves históricas; si alguien las rompe, la prueba falla.

| `errorCode` | HTTP | Origen |
|---|---|---|
| `VALIDATION_ERROR` | 400 | Validación de campos (incluye `fields`) |
| `BAD_REQUEST`, `MALFORMED_REQUEST`, `INVALID_PARAMETER` | 400 | Datos o formato inválidos |
| `UNSUPPORTED_API_VERSION` | 400 | `ApiVersionFilter` |
| `INVALID_REFRESH_TOKEN` | 401 | Refresh token inválido, usado o vencido |
| `FORBIDDEN`, `ACCESS_DENIED` | 403 | Operación o recurso no permitido |
| `RESOURCE_NOT_FOUND` | 404 | Recurso inexistente |
| `CONFLICT`, `DATA_INTEGRITY_VIOLATION` | 409 | Conflicto de estado o integridad |
| `TOO_MANY_LOGIN_ATTEMPTS` | 429 | Bloqueo por intentos fallidos (cabecera `Retry-After`) |
| `INTERNAL_ERROR` | 500 | Error inesperado |

### 3. HATEOAS ligero y aditivo en respuestas paginadas

`PageLinksResponseAdvice` envuelve cualquier `Page` JSON en `PageWithLinks`, que conserva todas
las claves originales (`@JsonUnwrapped`) y agrega `links` con `self`, `first`, `last` y, cuando
aplica, `prev` y `next`. Los enlaces son relativos (ruta y consulta de la petición con `page` y
`size` reemplazados), de modo que siguen siendo válidos detrás del proxy de Render.

## Alternativas consideradas

| Alternativa | Motivo de descarte |
|---|---|
| Versionado en la URL (`/api/v1/...`) | Cambia todas las rutas y rompe al frontend actual. |
| Versionado por tipo de contenido (`Accept: application/vnd...`) | Más difícil de probar en Swagger y en pruebas manuales; mayor complejidad para el cliente. |
| `spring-boot-starter-hateoas` (HAL) | Cambia la forma del JSON de las páginas (`_embedded`, `_links`) y añade una dependencia al contenedor de 512 MB. |
| Serializador `@JsonComponent` de `PageImpl` | Spring Boot 4 usa Jackson 3, donde la anotación y las clases cambian; `ResponseBodyAdvice` con `@JsonUnwrapped` es independiente de esa versión y deja el JSON original intacto. |
| Reemplazar el formato de error por RFC 7807 (`application/problem+json`) | Rompería `error`, `message` y `fields`. Puede ofrecerse más adelante bajo una versión nueva. |

## Consecuencias

**Positivas**

- Compatibilidad total con el frontend: ninguna clave existente cambia.
- Todo error es trazable de extremo a extremo (`traceId` en respuesta, cabecera y logs).
- El contrato queda documentado y verificable en `/v3/api-docs` y en Swagger UI.

**Negativas y riesgos**

- El filtro de versión escribe el JSON de error a mano (se ejecuta antes del
  `DispatcherServlet`), por lo que hay que mantener ese formato sincronizado con
  `GlobalExceptionHandler`; lo cubren `ApiVersionFilterTest` y `ApiContractIntegrationTest`.
- Solo existe la versión `1`. El mecanismo está listo, pero no hay aún un segundo contrato.
- CORS no declara `X-API-Version` entre las cabeceras permitidas (una prueba exige la lista
  exacta). Un cliente de otro origen que quiera enviarla debe ampliar esa lista.

## Evidencia

- `core/filter/ApiVersionFilter.java`, `core/filter/TraceIdFilter.java`
- `core/exception/GlobalExceptionHandler.java`
- `core/hateoas/PageLinksResponseAdvice.java`, `core/hateoas/PageWithLinks.java`
- `core/config/OpenApiConfig.java`
- Pruebas: `ApiVersionFilterTest`, `ErrorContractLockTest`, `PageLinksResponseAdviceTest`,
  `ApiContractIntegrationTest`
