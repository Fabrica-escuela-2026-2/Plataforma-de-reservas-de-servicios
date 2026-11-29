package com.udea.service_platform.modules.core.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefreshTokenStoreTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-28T12:00:00Z"));
    private final RefreshTokenStore store = new RefreshTokenStore(clock, 1);

    @Test
    void issuedToken_canBeConsumedOnlyOnce() {
        String token = store.issue(7L, "a@test.com");

        Optional<RefreshTokenStore.RefreshSession> first = store.consume(token);
        assertTrue(first.isPresent());
        assertEquals(7L, first.get().idUsuario());
        assertEquals("a@test.com", first.get().correo());

        assertTrue(store.consume(token).isEmpty(), "un refresh token canjeado no puede reutilizarse (rotacion)");
    }

    @Test
    void issuedTokens_areUniqueAndOpaque() {
        String first = store.issue(1L, "a@test.com");
        String second = store.issue(1L, "a@test.com");

        assertNotEquals(first, second);
        assertTrue(first.length() >= 43, "256 bits en Base64 URL");
        assertFalse(first.contains("a@test.com"));
    }

    @Test
    void unknownBlankOrNullTokens_areRejected() {
        assertTrue(store.consume("no-existe").isEmpty());
        assertTrue(store.consume("   ").isEmpty());
        assertTrue(store.consume(null).isEmpty());
    }

    @Test
    void expiredToken_isRejected() {
        String token = store.issue(1L, "a@test.com");
        clock.advance(Duration.ofMinutes(61));

        assertTrue(store.consume(token).isEmpty());
    }

    @Test
    void revokedToken_isRejected() {
        String token = store.issue(1L, "a@test.com");

        store.revoke(token);

        assertTrue(store.consume(token).isEmpty());
    }

    @Test
    void revokeAllForUser_leavesOtherUsersUntouched() {
        String user1a = store.issue(1L, "a@test.com");
        String user1b = store.issue(1L, "a@test.com");
        String user2 = store.issue(2L, "b@test.com");

        store.revokeAllForUser(1L);

        assertTrue(store.consume(user1a).isEmpty());
        assertTrue(store.consume(user1b).isEmpty());
        assertTrue(store.consume(user2).isPresent());
    }

    @Test
    void revokedAccessToken_isReportedUntilItExpires() {
        store.revokeAccessToken("jti-1", clock.instant().plus(Duration.ofMinutes(10)));

        assertTrue(store.isAccessTokenRevoked("jti-1"));
        assertFalse(store.isAccessTokenRevoked("jti-2"));
        assertFalse(store.isAccessTokenRevoked(null));
    }

    @Test
    void revokingAlreadyExpiredAccessToken_isIgnored() {
        store.revokeAccessToken("jti-viejo", clock.instant().minusSeconds(1));

        assertEquals(0, store.revokedAccessTokenCount());
    }

    @Test
    void expiredEntries_arePurgedOpportunistically() {
        store.revokeAccessToken("jti-1", clock.instant().plus(Duration.ofMinutes(10)));
        String token = store.issue(1L, "a@test.com");
        assertEquals(1, store.revokedAccessTokenCount());
        assertEquals(1, store.refreshTokenCount());

        clock.advance(Duration.ofMinutes(90));
        store.issue(2L, "b@test.com");

        assertEquals(0, store.revokedAccessTokenCount());
        assertEquals(1, store.refreshTokenCount(), "solo queda el token nuevo");
        assertTrue(store.consume(token).isEmpty());
    }
}
