package com.udea.service_platform.modules.core.security;

import com.udea.service_platform.modules.core.exception.InvalidRefreshTokenException;
import com.udea.service_platform.modules.core.exception.TooManyLoginAttemptsException;
import com.udea.service_platform.modules.users.dto.LoginResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * Orquesta el ciclo de vida de la sesion (seccion 3.4): emision de access + refresh token,
 * rotacion en {@code /api/auth/refresh}, revocacion en {@code /api/auth/logout} y bloqueo por
 * intentos fallidos. Sin base de datos: usa {@link RefreshTokenStore} y {@link LoginAttemptStore}.
 */
@Service
@RequiredArgsConstructor
public class AuthSessionService {

    private final JwtUtil jwtUtil;
    private final UserDetailsService userDetailsService;
    private final RefreshTokenStore refreshTokenStore;
    private final LoginAttemptStore loginAttemptStore;

    /** @throws TooManyLoginAttemptsException si el correo esta bloqueado temporalmente (HTTP 429). */
    public void assertLoginAllowed(String correo) {
        long remaining = loginAttemptStore.remainingLockSeconds(correo);
        if (remaining > 0) {
            throw new TooManyLoginAttemptsException(remaining);
        }
    }

    public void recordLoginFailure(String correo) {
        loginAttemptStore.recordFailure(correo);
    }

    public void recordLoginSuccess(String correo) {
        loginAttemptStore.recordSuccess(correo);
    }

    /** Crea la sesion: access token (conserva {@code jwt}) y refresh token aditivo. */
    public LoginResponse openSession(UserDetailsImpl user) {
        String jwt = jwtUtil.generateToken(user.getCorreo(), user.getIdUsuario(), user.getRol());
        String refreshToken = refreshTokenStore.issue(user.getIdUsuario(), user.getCorreo());
        return LoginResponse.builder()
                .jwt(jwt)
                .idUsuario(user.getIdUsuario())
                .nombre(user.getNombre())
                .correo(user.getCorreo())
                .rol(user.getRol())
                .refreshToken(refreshToken)
                .build();
    }

    /**
     * Canjea un refresh token (un solo uso) y emite un par nuevo. Se vuelve a leer al usuario
     * para respetar cambios de rol o una cuenta inactivada despues del login.
     *
     * @throws InvalidRefreshTokenException si el token es invalido, ya usado, vencido o la cuenta ya no esta activa
     */
    public LoginResponse refresh(String refreshToken) {
        RefreshTokenStore.RefreshSession session = refreshTokenStore.consume(refreshToken)
                .orElseThrow(InvalidRefreshTokenException::new);

        UserDetails details;
        try {
            details = userDetailsService.loadUserByUsername(session.correo());
        } catch (UsernameNotFoundException e) {
            throw new InvalidRefreshTokenException();
        }
        if (!(details instanceof UserDetailsImpl user) || !user.isEnabled()) {
            throw new InvalidRefreshTokenException();
        }
        return openSession(user);
    }

    /**
     * Cierra la sesion: revoca el {@code jti} del access token presentado y todos los refresh
     * tokens del usuario (cierre de sesion en todos sus dispositivos).
     */
    public void logout(String accessToken, String refreshToken) {
        if (accessToken != null && jwtUtil.isTokenValid(accessToken)) {
            Date expiration = jwtUtil.extractExpiration(accessToken);
            refreshTokenStore.revokeAccessToken(jwtUtil.extractJti(accessToken),
                    expiration == null ? null : expiration.toInstant());
            refreshTokenStore.revokeAllForUser(jwtUtil.extractIdUsuario(accessToken));
        }
        refreshTokenStore.revoke(refreshToken);
    }
}
