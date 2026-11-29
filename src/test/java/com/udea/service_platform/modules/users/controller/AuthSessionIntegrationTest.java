package com.udea.service_platform.modules.users.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.udea.service_platform.TestEmbeddedPostgres;
import com.udea.service_platform.modules.users.dto.LoginRequest;
import com.udea.service_platform.modules.users.dto.RefreshTokenRequest;
import com.udea.service_platform.modules.users.model.Role;
import com.udea.service_platform.modules.users.model.User;
import com.udea.service_platform.modules.users.repository.RoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ciclo completo de sesion (seccion 3.4) con el contexto real: login con refresh token,
 * rotacion, logout con revocacion del jti y bloqueo por fuerza bruta.
 *
 * <p>El endpoint protegido de prueba es {@code /actuator/info}: exige autenticacion y no
 * depende de tablas de negocio.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Sql(scripts = "/test-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class AuthSessionIntegrationTest {

    private static final String PASSWORD = "ClaveSegura123!";
    private static final String PROTECTED_ENDPOINT = "/actuator/info";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> TestEmbeddedPostgres.POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Role rolCliente;

    @BeforeEach
    void setUp() {
        rolCliente = roleRepository.findAll().stream()
                .filter(role -> "Cliente".equals(role.getNombre()))
                .findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().nombre("Cliente").build()));
    }

    private void createUser(Long idUsuario, String correo) {
        jdbcTemplate.update(
                "INSERT INTO \"Usuarios\" (id_usuario, nombre, correo, password_hash, estado_cuenta, rol_usuario) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                idUsuario, "Usuario Sesion", correo, passwordEncoder.encode(PASSWORD), User.ESTADO_ACTIVA,
                rolCliente.getIdRol());
    }

    private ResultActions login(String correo, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        LoginRequest.builder().correo(correo).password(password).build())));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        RefreshTokenRequest.builder().refreshToken(refreshToken).build())));
    }

    private String loginBody(String correo) throws Exception {
        return login(correo, PASSWORD)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void login_returnsJwtAndRefreshToken() throws Exception {
        createUser(930001L, "sesion-login@test.com");

        login("sesion-login@test.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jwt").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.correo").value("sesion-login@test.com"));
    }

    @Test
    void refresh_rotatesTokens_andRejectsReuseOfTheOldOne() throws Exception {
        createUser(930002L, "sesion-refresh@test.com");
        String body = loginBody("sesion-refresh@test.com");
        String oldRefresh = JsonPath.read(body, "$.refreshToken");
        String oldJwt = JsonPath.read(body, "$.jwt");

        String renewedBody = refresh(oldRefresh)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jwt").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        String newRefresh = JsonPath.read(renewedBody, "$.refreshToken");
        String newJwt = JsonPath.read(renewedBody, "$.jwt");
        assertNotEquals(oldRefresh, newRefresh);
        assertNotEquals(oldJwt, newJwt, "cada emision lleva un jti distinto");

        refresh(oldRefresh)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REFRESH_TOKEN"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.error").isNotEmpty());

        refresh(newRefresh).andExpect(status().isOk());
    }

    @Test
    void refresh_withUnknownToken_returns401_andBlankReturns400() throws Exception {
        refresh("token-que-no-existe")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REFRESH_TOKEN"));

        refresh("")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.refreshToken").value("El refresh token es obligatorio"));
    }

    @Test
    void logout_revokesTheAccessToken_andTheRefreshToken() throws Exception {
        createUser(930003L, "sesion-logout@test.com");
        String body = loginBody("sesion-logout@test.com");
        String jwt = JsonPath.read(body, "$.jwt");
        String refreshToken = JsonPath.read(body, "$.refreshToken");

        mockMvc.perform(get(PROTECTED_ENDPOINT).header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Sesión cerrada"));

        mockMvc.perform(get(PROTECTED_ENDPOINT).header("Authorization", "Bearer " + jwt))
                .andExpect(status().isUnauthorized());

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void logout_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized());
    }

    @Test
    void bruteForce_locksTheAccount_evenForTheCorrectPassword() throws Exception {
        createUser(930004L, "sesion-bloqueo@test.com");

        for (int i = 0; i < 5; i++) {
            login("sesion-bloqueo@test.com", "ClaveEquivocada123!")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Correo o contraseña inválidos"));
        }

        login("sesion-bloqueo@test.com", PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.errorCode").value("TOO_MANY_LOGIN_ATTEMPTS"))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.details.retryAfterSeconds").isNumber());
    }

    @Test
    void unknownAccounts_areAlsoLocked_withoutRevealingWhetherTheyExist() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("fantasma-bloqueo@test.com", PASSWORD).andExpect(status().isUnauthorized());
        }

        login("fantasma-bloqueo@test.com", PASSWORD).andExpect(status().isTooManyRequests());
    }
}
