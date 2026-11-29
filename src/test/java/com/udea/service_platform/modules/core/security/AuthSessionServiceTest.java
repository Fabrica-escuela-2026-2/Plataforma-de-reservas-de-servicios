package com.udea.service_platform.modules.core.security;

import com.udea.service_platform.modules.core.exception.InvalidRefreshTokenException;
import com.udea.service_platform.modules.core.exception.TooManyLoginAttemptsException;
import com.udea.service_platform.modules.users.dto.LoginResponse;
import com.udea.service_platform.modules.users.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthSessionServiceTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-28T12:00:00Z"));
    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final UserDetailsService userDetailsService = mock(UserDetailsService.class);
    private final RefreshTokenStore refreshTokenStore = new RefreshTokenStore(clock, 24);
    private final LoginAttemptStore loginAttemptStore = new LoginAttemptStore(clock, 2, 10, 15);
    private final AuthSessionService service =
            new AuthSessionService(jwtUtil, userDetailsService, refreshTokenStore, loginAttemptStore);

    private final UserDetailsImpl activeUser = new UserDetailsImpl(7L, "a@test.com", "pass", "Ana", "CLIENTE");

    private void stubJwtGeneration() {
        when(jwtUtil.generateToken(anyString(), anyLong(), anyString())).thenReturn("jwt-1", "jwt-2", "jwt-3");
    }

    @Test
    void openSession_returnsJwtAndRefreshToken() {
        stubJwtGeneration();

        LoginResponse response = service.openSession(activeUser);

        assertEquals("jwt-1", response.getJwt());
        assertNotNull(response.getRefreshToken());
        assertEquals(7L, response.getIdUsuario());
        assertEquals("a@test.com", response.getCorreo());
        assertEquals("CLIENTE", response.getRol());
    }

    @Test
    void refresh_rotatesTheRefreshToken() {
        stubJwtGeneration();
        when(userDetailsService.loadUserByUsername("a@test.com")).thenReturn(activeUser);
        LoginResponse login = service.openSession(activeUser);

        LoginResponse renewed = service.refresh(login.getRefreshToken());

        assertEquals("jwt-2", renewed.getJwt());
        assertNotEquals(login.getRefreshToken(), renewed.getRefreshToken());
        assertThrows(InvalidRefreshTokenException.class, () -> service.refresh(login.getRefreshToken()),
                "el refresh token anterior ya no sirve");
        assertNotNull(service.refresh(renewed.getRefreshToken()));
    }

    @Test
    void refresh_unknownToken_isRejected() {
        assertThrows(InvalidRefreshTokenException.class, () -> service.refresh("desconocido"));
    }

    @Test
    void refresh_rejectsAccountsInactivatedAfterLogin() {
        stubJwtGeneration();
        String refreshToken = service.openSession(activeUser).getRefreshToken();
        when(userDetailsService.loadUserByUsername("a@test.com")).thenReturn(
                new UserDetailsImpl(7L, "a@test.com", "pass", "Ana", "CLIENTE", User.ESTADO_INACTIVA));

        assertThrows(InvalidRefreshTokenException.class, () -> service.refresh(refreshToken));
    }

    @Test
    void refresh_rejectsDeletedUsers() {
        stubJwtGeneration();
        String refreshToken = service.openSession(activeUser).getRefreshToken();
        when(userDetailsService.loadUserByUsername("a@test.com")).thenThrow(new UsernameNotFoundException("no existe"));

        assertThrows(InvalidRefreshTokenException.class, () -> service.refresh(refreshToken));
    }

    @Test
    void logout_revokesTheAccessTokenJtiAndAllRefreshTokensOfTheUser() {
        stubJwtGeneration();
        String refreshToken = service.openSession(activeUser).getRefreshToken();
        String otherDeviceToken = service.openSession(activeUser).getRefreshToken();
        when(jwtUtil.isTokenValid("access")).thenReturn(true);
        when(jwtUtil.extractJti("access")).thenReturn("jti-acceso");
        when(jwtUtil.extractExpiration("access")).thenReturn(Date.from(clock.instant().plus(Duration.ofHours(1))));
        when(jwtUtil.extractIdUsuario("access")).thenReturn(7L);

        service.logout("access", refreshToken);

        assertTrue(refreshTokenStore.isAccessTokenRevoked("jti-acceso"));
        assertTrue(refreshTokenStore.consume(refreshToken).isEmpty());
        assertTrue(refreshTokenStore.consume(otherDeviceToken).isEmpty());
    }

    @Test
    void logout_withoutAValidAccessToken_stillRevokesTheGivenRefreshToken() {
        stubJwtGeneration();
        String refreshToken = service.openSession(activeUser).getRefreshToken();

        service.logout(null, refreshToken);

        assertTrue(refreshTokenStore.consume(refreshToken).isEmpty());
    }

    @Test
    void assertLoginAllowed_throwsWithRetryAfter_onceLocked() {
        service.assertLoginAllowed("a@test.com");
        service.recordLoginFailure("a@test.com");
        service.recordLoginFailure("a@test.com");

        TooManyLoginAttemptsException ex =
                assertThrows(TooManyLoginAttemptsException.class, () -> service.assertLoginAllowed("a@test.com"));

        assertEquals(15 * 60, ex.getRetryAfterSeconds());
    }

    @Test
    void recordLoginSuccess_clearsTheFailures() {
        service.recordLoginFailure("a@test.com");
        service.recordLoginSuccess("a@test.com");
        service.recordLoginFailure("a@test.com");

        service.assertLoginAllowed("a@test.com");
    }
}
