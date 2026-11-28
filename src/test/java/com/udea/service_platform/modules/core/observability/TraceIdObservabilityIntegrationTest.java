package com.udea.service_platform.modules.core.observability;

import com.jayway.jsonpath.JsonPath;
import com.udea.service_platform.TestEmbeddedPostgres;
import com.udea.service_platform.modules.core.filter.TraceIdFilter;
import com.udea.service_platform.modules.core.security.UserDetailsImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de integracion rapidas (Fase 1) de los tres pilares de observabilidad y
 * contrato de errores de la seccion 3.1/3.3:
 *
 * <ul>
 *   <li>payload de error uniforme con {@code traceId}/{@code errorCode} correlacionado
 *       con la cabecera {@code X-Trace-Id};</li>
 *   <li>{@code /actuator/health} publico (health checks de Render);</li>
 *   <li>{@code /actuator/prometheus} expuesto en formato Prometheus.</li>
 * </ul>
 *
 * <p>Un unico contexto Spring compartido para que el coste sea un solo arranque.</p>
 *
 * <p>{@code @AutoConfigureMetrics} es obligatorio en Spring Boot 4: sin el,
 * {@code spring-boot-starter-actuator-test} inyecta
 * {@code management.defaults.metrics.export.enabled=false} en el contexto de prueba y el
 * endpoint {@code /actuator/prometheus} no se auto-configura (404/500).</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Sql(scripts = "/test-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class TraceIdObservabilityIntegrationTest {

    private static final Long RECURSO_INEXISTENTE = 999999999L;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> TestEmbeddedPostgres.POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void errorOn404_includesUniformKeysAndEchoesTraceId() throws Exception {
        UserDetailsImpl proveedor =
                new UserDetailsImpl(9701L, "proveedor@test.com", "password", "Proveedor", "PROVEEDOR");

        MvcResult result = mockMvc.perform(patch("/api/resources/" + RECURSO_INEXISTENTE + "/inactivate")
                        .with(user(proveedor)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("El recurso no existe"))
                .andExpect(jsonPath("$.message").value("El recurso no existe"))
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(header().exists(TraceIdFilter.HEADER))
                .andReturn();

        String bodyTraceId = JsonPath.read(result.getResponse().getContentAsString(), "$.traceId");
        assertEquals(result.getResponse().getHeader(TraceIdFilter.HEADER), bodyTraceId,
                "el traceId del body debe ser el mismo que el de la cabecera X-Trace-Id");
    }

    @Test
    void validationError_keepsFieldsAndAddsUniformKeys() throws Exception {
        String payload = """
                {"nombre": "Juan", "correo": "juan@test.com", "password": "password123", "idRol": null}
                """;

        mockMvc.perform(post("/api/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Error de validación"))
                .andExpect(jsonPath("$.fields.idRol").value("Debe seleccionar un rol"))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(header().exists(TraceIdFilter.HEADER));
    }

    @Test
    void healthEndpoint_isPublicAndReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void prometheusEndpoint_exposesMetricsInPrometheusFormat() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = result.getResponse().getContentType();
        assertNotNull(contentType, "el endpoint de metricas debe indicar content type");
        assertTrue(contentType.contains("text/plain") || contentType.contains("openmetrics"),
                "content type inesperado para el formato Prometheus: " + contentType);
        assertTrue(result.getResponse().getContentAsString().contains("jvm_"),
                "se esperaban metricas JVM en la salida de Prometheus");
    }

    @Test
    void publicEndpoint_echoesTraceIdHeader() throws Exception {
        mockMvc.perform(get("/api/services"))
                .andExpect(status().isOk())
                .andExpect(header().exists(TraceIdFilter.HEADER));
    }
}
