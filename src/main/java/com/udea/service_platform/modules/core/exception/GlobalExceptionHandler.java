package com.udea.service_platform.modules.core.exception;

import com.udea.service_platform.modules.core.filter.TraceIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Payload de error uniforme y <strong>aditivo</strong> (seccion 3.1/3.3):
 *
 * <ul>
 *   <li>Claves historicas conservadas tal cual: {@code error} (mensaje), {@code fields}
 *       (errores de validacion por campo) y {@code message} (usado por AuthController
 *       para los 401). El frontend Astro ({@code api.ts}) y las pruebas existentes las
 *       consumen: no pueden eliminarse ni renombrarse.</li>
 *   <li>Claves nuevas: {@code errorCode} (codigo estable para el cliente),
 *       {@code traceId} (correlacion con los logs, ver {@link TraceIdFilter}) y
 *       {@code details} (contexto adicional estructurado).</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    static final String CODE_BAD_REQUEST = "BAD_REQUEST";
    static final String CODE_VALIDATION_ERROR = "VALIDATION_ERROR";
    static final String CODE_NOT_FOUND = "RESOURCE_NOT_FOUND";
    static final String CODE_FORBIDDEN = "FORBIDDEN";
    static final String CODE_CONFLICT = "CONFLICT";
    static final String CODE_DATA_INTEGRITY = "DATA_INTEGRITY_VIOLATION";
    static final String CODE_ACCESS_DENIED = "ACCESS_DENIED";
    static final String CODE_MALFORMED_REQUEST = "MALFORMED_REQUEST";
    static final String CODE_INVALID_PARAMETER = "INVALID_PARAMETER";
    static final String CODE_INTERNAL_ERROR = "INTERNAL_ERROR";
    static final String CODE_TOO_MANY_LOGIN_ATTEMPTS = "TOO_MANY_LOGIN_ATTEMPTS";
    static final String CODE_INVALID_REFRESH_TOKEN = "INVALID_REFRESH_TOKEN";

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Illegal argument: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(body(CODE_BAD_REQUEST, ex.getMessage(), null));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleResourceNotFound(ResourceNotFoundException ex) {
        log.warn("Resource not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body(CODE_NOT_FOUND, ex.getMessage(), null));
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    public ResponseEntity<Map<String, Object>> handleForbiddenOperation(ForbiddenOperationException ex) {
        log.warn("Forbidden operation: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body(CODE_FORBIDDEN, ex.getMessage(), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationErrors(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = ((FieldError) error).getField();
            String message = error.getDefaultMessage();
            fieldErrors.put(fieldName, message);
        });

        Map<String, Object> body = body(CODE_VALIDATION_ERROR, "Error de validación", fieldErrors);
        // Clave historica del contrato: se mantiene ademas de "details".
        body.put("fields", fieldErrors);
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(ConflictException ex) {
        log.warn("Conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body(CODE_CONFLICT, ex.getMessage(), null));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.error("Database integrity error: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(
                body(CODE_DATA_INTEGRITY,
                        "Error de integridad de datos. Verifique que los datos sean correctos.", null));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body(CODE_ACCESS_DENIED, "Acceso denegado", null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMessageNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(body(CODE_MALFORMED_REQUEST, "Cuerpo de la petición inválido", null));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Type mismatch on parameter '{}'", ex.getName());
        Map<String, Object> details = Map.of("parameter", ex.getName());
        return ResponseEntity.badRequest().body(body(CODE_INVALID_PARAMETER,
                "El parámetro '" + ex.getName() + "' tiene un formato inválido", details));
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<Map<String, Object>> handleTooManyLoginAttempts(TooManyLoginAttemptsException ex) {
        log.warn("Login bloqueado temporalmente; reintentar en {} s", ex.getRetryAfterSeconds());
        Map<String, Object> details = Map.of("retryAfterSeconds", ex.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(body(CODE_TOO_MANY_LOGIN_ATTEMPTS, ex.getMessage(), details));
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidRefreshToken(InvalidRefreshTokenException ex) {
        log.warn("Refresh token rechazado");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(body(CODE_INVALID_REFRESH_TOKEN, ex.getMessage(), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGenericException(Exception ex) {
        log.error("Unexpected error: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                body(CODE_INTERNAL_ERROR, "Error interno del servidor", null));
    }

    /**
     * Construye el payload uniforme sin tocar las claves historicas.
     * {@code traceId} es {@code null} cuando no hay peticion en curso (pruebas
     * standalone sin {@link TraceIdFilter}); en el flujo real siempre esta presente.
     */
    private Map<String, Object> body(String errorCode, String message, Map<String, ?> details) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        body.put("message", message);
        body.put("errorCode", errorCode);
        body.put("traceId", MDC.get(TraceIdFilter.MDC_KEY));
        body.put("details", details);
        return body;
    }
}
