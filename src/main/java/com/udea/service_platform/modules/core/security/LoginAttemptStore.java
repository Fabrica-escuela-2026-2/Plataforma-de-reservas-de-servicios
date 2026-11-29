package com.udea.service_platform.modules.core.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bloqueo temporal por fuerza bruta (seccion 3.4), en memoria y sin cambios de esquema.
 *
 * <p>Regla por defecto: {@code 5} intentos fallidos dentro de una ventana de {@code 15} minutos
 * bloquean el login de ese correo durante {@code 15} minutos. Se cuenta por el correo enviado,
 * exista o no la cuenta, para no revelar que correos estan registrados. Un login correcto
 * reinicia el contador.</p>
 *
 * <p>Las entradas vencidas se limpian de forma oportunista (como maximo una vez por minuto) y
 * el mapa tiene un tope de claves para que un atacante que varie correos no agote la memoria
 * del contenedor (Render 512 MB). El estado se pierde al reiniciar la aplicacion.</p>
 */
@Component
public class LoginAttemptStore {

    static final int MAX_TRACKED_KEYS = 10_000;
    private static final Duration PURGE_INTERVAL = Duration.ofMinutes(1);

    private static final class Attempts {
        private final Instant windowStart;
        private int failures;
        private Instant lockedUntil;

        private Attempts(Instant windowStart) {
            this.windowStart = windowStart;
        }

        private boolean isExpired(Instant now, Duration window) {
            if (lockedUntil != null) {
                return !now.isBefore(lockedUntil);
            }
            return now.isAfter(windowStart.plus(window));
        }
    }

    private final Clock clock;
    private final int maxAttempts;
    private final Duration window;
    private final Duration lockDuration;
    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private volatile Instant nextPurge = Instant.EPOCH;

    @Autowired
    public LoginAttemptStore(
            Clock clock,
            @Value("${app.security.login.max-attempts:5}") int maxAttempts,
            @Value("${app.security.login.window-minutes:15}") long windowMinutes,
            @Value("${app.security.login.lock-minutes:15}") long lockMinutes) {
        this.clock = clock;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.window = Duration.ofMinutes(Math.max(1, windowMinutes));
        this.lockDuration = Duration.ofMinutes(Math.max(1, lockMinutes));
    }

    /** Segundos restantes de bloqueo para ese correo; {@code 0} si puede intentar el login. */
    public long remainingLockSeconds(String key) {
        Attempts current = attempts.get(normalize(key));
        if (current == null || current.lockedUntil == null) {
            return 0;
        }
        Duration remaining = Duration.between(clock.instant(), current.lockedUntil);
        if (remaining.isNegative() || remaining.isZero()) {
            return 0;
        }
        return remaining.getSeconds() + (remaining.getNano() > 0 ? 1 : 0);
    }

    /** Registra un intento fallido; al alcanzar el maximo inicia el bloqueo. */
    public void recordFailure(String key) {
        String normalized = normalize(key);
        Instant now = clock.instant();
        purgeIfDue(now);
        if (!attempts.containsKey(normalized) && attempts.size() >= MAX_TRACKED_KEYS) {
            return;
        }
        attempts.compute(normalized, (k, current) -> {
            Attempts entry = current;
            if (entry == null || entry.isExpired(now, window)) {
                entry = new Attempts(now);
            }
            if (entry.lockedUntil != null) {
                return entry;
            }
            entry.failures++;
            if (entry.failures >= maxAttempts) {
                entry.lockedUntil = now.plus(lockDuration);
            }
            return entry;
        });
    }

    /** Un login correcto reinicia el contador de ese correo. */
    public void recordSuccess(String key) {
        attempts.remove(normalize(key));
    }

    int trackedKeys() {
        return attempts.size();
    }

    private void purgeIfDue(Instant now) {
        if (now.isBefore(nextPurge)) {
            return;
        }
        nextPurge = now.plus(PURGE_INTERVAL);
        attempts.entrySet().removeIf(entry -> entry.getValue().isExpired(now, window));
    }

    private static String normalize(String key) {
        return key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
    }
}
