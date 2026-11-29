package com.udea.service_platform.modules.core.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoginAttemptStoreTest {

    private static final String CORREO = "usuario@test.com";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-28T12:00:00Z"));
    // 3 intentos, ventana de 10 min, bloqueo de 15 min
    private final LoginAttemptStore store = new LoginAttemptStore(clock, 3, 10, 15);

    private void fail(String correo, int times) {
        for (int i = 0; i < times; i++) {
            store.recordFailure(correo);
        }
    }

    @Test
    void doesNotLock_beforeReachingMaxAttempts() {
        fail(CORREO, 2);

        assertEquals(0, store.remainingLockSeconds(CORREO));
    }

    @Test
    void locksForConfiguredDuration_afterMaxAttempts() {
        fail(CORREO, 3);

        assertEquals(15 * 60, store.remainingLockSeconds(CORREO));
    }

    @Test
    void remainingSeconds_countDownWithTime() {
        fail(CORREO, 3);
        clock.advance(Duration.ofMinutes(5));

        assertEquals(10 * 60, store.remainingLockSeconds(CORREO));
    }

    @Test
    void unlocks_afterLockDuration_andStartsFresh() {
        fail(CORREO, 3);
        clock.advance(Duration.ofMinutes(15));

        assertEquals(0, store.remainingLockSeconds(CORREO));

        fail(CORREO, 2);
        assertEquals(0, store.remainingLockSeconds(CORREO), "el contador debe reiniciarse tras el bloqueo");
    }

    @Test
    void failuresOutsideTheWindow_doNotAccumulate() {
        fail(CORREO, 2);
        clock.advance(Duration.ofMinutes(11));
        fail(CORREO, 1);

        assertEquals(0, store.remainingLockSeconds(CORREO));

        fail(CORREO, 2);
        assertEquals(15 * 60, store.remainingLockSeconds(CORREO));
    }

    @Test
    void successfulLogin_resetsTheCounter() {
        fail(CORREO, 2);
        store.recordSuccess(CORREO);
        fail(CORREO, 2);

        assertEquals(0, store.remainingLockSeconds(CORREO));
    }

    @Test
    void keys_areCaseAndWhitespaceInsensitive() {
        store.recordFailure("USUARIO@Test.com ");
        store.recordFailure(" usuario@test.com");
        store.recordFailure("usuario@test.com");

        assertEquals(15 * 60, store.remainingLockSeconds(CORREO));
    }

    @Test
    void accounts_areTrackedIndependently() {
        fail(CORREO, 3);

        assertEquals(0, store.remainingLockSeconds("otro@test.com"));
    }

    @Test
    void doesNotTrackNewKeys_beyondTheCap() {
        for (int i = 0; i < LoginAttemptStore.MAX_TRACKED_KEYS; i++) {
            store.recordFailure("usuario" + i + "@test.com");
        }
        assertEquals(LoginAttemptStore.MAX_TRACKED_KEYS, store.trackedKeys());

        fail("nuevo@test.com", 3);

        assertEquals(LoginAttemptStore.MAX_TRACKED_KEYS, store.trackedKeys());
        assertEquals(0, store.remainingLockSeconds("nuevo@test.com"));
    }

    @Test
    void expiredEntries_arePurged() {
        fail(CORREO, 3);
        clock.advance(Duration.ofMinutes(16));

        store.recordFailure("otro@test.com");

        assertEquals(1, store.trackedKeys(), "la entrada con bloqueo vencido debe limpiarse");
    }
}
