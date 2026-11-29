package com.udea.service_platform.modules.core.exception;

/**
 * El refresh token no existe, ya fue usado (rotacion), esta vencido o fue revocado.
 * {@link GlobalExceptionHandler} la traduce a HTTP 401.
 */
public class InvalidRefreshTokenException extends RuntimeException {

    public InvalidRefreshTokenException() {
        super("Refresh token inválido o expirado");
    }
}
