package com.udea.service_platform.modules.core.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Estado de sesion en memoria (seccion 3.4), sin cambios de esquema:
 *
 * <ul>
 *   <li><strong>Refresh tokens</strong> opacos y aleatorios. Solo se guarda su hash SHA-256 y cada
 *       uso los consume (rotacion): reutilizar uno ya canjeado falla.</li>
 *   <li><strong>Revocacion de access tokens</strong> por {@code jti} hasta que el token venza por si
 *       solo, para que un logout invalide el JWT aunque aun no haya expirado.</li>
 * </ul>
 *
 * <p>Compromiso conocido: al reiniciar la aplicacion (Render free duerme el servicio) se pierden
 * los refresh tokens y la lista de revocados; los usuarios deben iniciar sesion de nuevo.
 * Los vencidos se limpian de forma oportunista (una vez por minuto como maximo).</p>
 */
@Component
public class RefreshTokenStore {

    /** Datos minimos de la sesion asociada a un refresh token canjeado. */
    public record RefreshSession(Long idUsuario, String correo) {
    }

    private record Entry(Long idUsuario, String correo, Instant expiresAt) {
    }

    private static final Duration PURGE_INTERVAL = Duration.ofMinutes(1);
    private static final int TOKEN_BYTES = 32;

    private final Clock clock;
    private final Duration refreshTtl;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Entry> refreshTokens = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Instant> revokedAccessTokens = new ConcurrentHashMap<>();
    private volatile Instant nextPurge = Instant.EPOCH;

    @Autowired
    public RefreshTokenStore(
            Clock clock,
            @Value("${app.security.refresh-token.ttl-hours:168}") long ttlHours) {
        this.clock = clock;
        this.refreshTtl = Duration.ofHours(Math.max(1, ttlHours));
    }

    /** Emite un refresh token nuevo para el usuario. */
    public String issue(Long idUsuario, String correo) {
        purgeIfDue();
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        refreshTokens.put(hash(token), new Entry(idUsuario, correo, clock.instant().plus(refreshTtl)));
        return token;
    }

    /**
     * Canjea (y elimina) el refresh token: es de un solo uso. Vacio si no existe, ya se uso,
     * esta vencido o fue revocado.
     */
    public Optional<RefreshSession> consume(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        Entry entry = refreshTokens.remove(hash(token));
        if (entry == null || !clock.instant().isBefore(entry.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(new RefreshSession(entry.idUsuario(), entry.correo()));
    }

    public void revoke(String token) {
        if (token != null && !token.isBlank()) {
            refreshTokens.remove(hash(token));
        }
    }

    /** Revoca todos los refresh tokens de un usuario (logout). */
    public void revokeAllForUser(Long idUsuario) {
        if (idUsuario != null) {
            refreshTokens.values().removeIf(entry -> idUsuario.equals(entry.idUsuario()));
        }
    }

    /** Marca el {@code jti} del access token como revocado hasta su vencimiento natural. */
    public void revokeAccessToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) {
            return;
        }
        purgeIfDue();
        if (expiresAt.isAfter(clock.instant())) {
            revokedAccessTokens.put(jti, expiresAt);
        }
    }

    public boolean isAccessTokenRevoked(String jti) {
        return jti != null && revokedAccessTokens.containsKey(jti);
    }

    int refreshTokenCount() {
        return refreshTokens.size();
    }

    int revokedAccessTokenCount() {
        return revokedAccessTokens.size();
    }

    private void purgeIfDue() {
        Instant now = clock.instant();
        if (now.isBefore(nextPurge)) {
            return;
        }
        nextPurge = now.plus(PURGE_INTERVAL);
        refreshTokens.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        revokedAccessTokens.values().removeIf(expiresAt -> !now.isBefore(expiresAt));
    }

    private static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
