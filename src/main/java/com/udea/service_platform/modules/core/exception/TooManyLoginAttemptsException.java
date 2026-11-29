package com.udea.service_platform.modules.core.exception;

/**
 * Se lanza cuando una cuenta supera el numero maximo de intentos de login fallidos
 * y queda bloqueada temporalmente. {@link GlobalExceptionHandler} la traduce a
 * HTTP 429 con la cabecera {@code Retry-After}.
 */
public class TooManyLoginAttemptsException extends RuntimeException {

    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(long retryAfterSeconds) {
        super("Demasiados intentos fallidos. Intente de nuevo más tarde.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
