package com.udea.service_platform.modules.core.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Revocacion por jti en el filtro JWT: un token revocado (logout) no autentica. */
class JwtAuthenticationFilterRevocationTest {

    private static final String TOKEN = "token-valido";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-28T12:00:00Z"));
    private final RefreshTokenStore store = new RefreshTokenStore(clock, 1);
    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final UserDetailsService userDetailsService = mock(UserDetailsService.class);

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private final FilterChain chain = new MockFilterChain();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + TOKEN);
        response = new MockHttpServletResponse();
        when(jwtUtil.isTokenValid(TOKEN)).thenReturn(true);
        when(jwtUtil.extractCorreo(TOKEN)).thenReturn("a@test.com");
        when(userDetailsService.loadUserByUsername("a@test.com"))
                .thenReturn(new UserDetailsImpl(1L, "a@test.com", "pass", "Ana", "CLIENTE"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @SuppressWarnings("unchecked")
    private JwtAuthenticationFilter filterWith(RefreshTokenStore availableStore) {
        ObjectProvider<RefreshTokenStore> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(availableStore);
        return new JwtAuthenticationFilter(jwtUtil, userDetailsService, provider);
    }

    @Test
    void revokedJti_doesNotAuthenticate() throws Exception {
        when(jwtUtil.extractJti(TOKEN)).thenReturn("jti-revocado");
        store.revokeAccessToken("jti-revocado", clock.instant().plus(Duration.ofHours(1)));

        filterWith(store).doFilter(request, response, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername("a@test.com");
    }

    @Test
    void nonRevokedJti_authenticates() throws Exception {
        when(jwtUtil.extractJti(TOKEN)).thenReturn("jti-vigente");

        filterWith(store).doFilter(request, response, chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void tokenWithoutJti_issuedBeforeTheChange_stillAuthenticates() throws Exception {
        when(jwtUtil.extractJti(TOKEN)).thenReturn(null);

        filterWith(store).doFilter(request, response, chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void withoutAStoreBean_theFilterBehavesAsBefore() throws Exception {
        filterWith(null).doFilter(request, response, chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
