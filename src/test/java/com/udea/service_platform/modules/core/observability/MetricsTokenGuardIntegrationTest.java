package com.udea.service_platform.modules.core.observability;

import com.udea.service_platform.TestEmbeddedPostgres;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Con {@code app.metrics.token} definido, {@code /actuator/prometheus} solo responde si la
 * peticion lleva la cabecera {@code X-Metrics-Token} correcta (configuracion de produccion en
 * Render). {@code /actuator/health} sigue siendo publico para los health checks.
 */
@SpringBootTest(properties = "app.metrics.token=" + MetricsTokenGuardIntegrationTest.VALOR_DE_PRUEBA)
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Sql(scripts = "/test-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class MetricsTokenGuardIntegrationTest {

    static final String VALOR_DE_PRUEBA = "valor-de-prueba-metricas";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> TestEmbeddedPostgres.POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void withoutToken_prometheusIsRejected() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withWrongToken_prometheusIsRejected() throws Exception {
        mockMvc.perform(get("/actuator/prometheus").header("X-Metrics-Token", "otro-valor"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withCorrectToken_prometheusResponds() throws Exception {
        mockMvc.perform(get("/actuator/prometheus").header("X-Metrics-Token", VALOR_DE_PRUEBA))
                .andExpect(status().isOk());
    }

    @Test
    void health_remainsPublic() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
