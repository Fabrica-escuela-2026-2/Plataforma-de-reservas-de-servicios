package com.udea.service_platform.modules.core.security;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilTest {

    private static JwtUtil newJwtUtil() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return new JwtUtil(Base64.getEncoder().encodeToString(key), 60_000);
    }

    @Test
    void generatedTokens_carryAUniqueJti() {
        JwtUtil jwtUtil = newJwtUtil();

        String first = jwtUtil.generateToken("a@test.com", 1L, "CLIENTE");
        String second = jwtUtil.generateToken("a@test.com", 1L, "CLIENTE");

        assertDoesNotThrow(() -> UUID.fromString(jwtUtil.extractJti(first)));
        assertNotEquals(jwtUtil.extractJti(first), jwtUtil.extractJti(second));
    }

    @Test
    void existingClaims_remainIntact() {
        JwtUtil jwtUtil = newJwtUtil();

        String token = jwtUtil.generateToken("a@test.com", 5L, "PROVEEDOR");

        assertTrue(jwtUtil.isTokenValid(token));
        assertEquals("a@test.com", jwtUtil.extractCorreo(token));
        assertEquals("PROVEEDOR", jwtUtil.extractRol(token));
        assertEquals(5L, jwtUtil.extractIdUsuario(token));
    }

    @Test
    void expiration_isInTheFuture() {
        JwtUtil jwtUtil = newJwtUtil();

        String token = jwtUtil.generateToken("a@test.com", 5L, "CLIENTE");

        assertTrue(jwtUtil.extractExpiration(token).after(new Date()));
    }
}
