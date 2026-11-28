package com.udea.service_platform.modules.core.web;

import com.udea.service_platform.TestEmbeddedPostgres;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato HTTP de la seccion 3.1 con el contexto completo: versionado por cabecera,
 * HATEOAS aditivo en respuestas paginadas y documentacion OpenAPI generada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/test-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class ApiContractIntegrationTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> TestEmbeddedPostgres.POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void withoutVersionHeader_defaultsToOneAndEchoesIt() throws Exception {
        mockMvc.perform(get("/api/services"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Version", "1"));
    }

    @Test
    void withSupportedVersion_echoesIt() throws Exception {
        mockMvc.perform(get("/api/services").header("X-API-Version", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Version", "1"));
    }

    @Test
    void withUnsupportedVersion_returnsUniform400() throws Exception {
        mockMvc.perform(get("/api/services").header("X-API-Version", "99"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-API-Version", "1"))
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_API_VERSION"))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void pagedResponse_keepsOriginalKeysAndAddsLinks() throws Exception {
        mockMvc.perform(get("/api/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").exists())
                .andExpect(jsonPath("$.number").exists())
                .andExpect(jsonPath("$.size").exists())
                .andExpect(jsonPath("$.totalPages").exists())
                .andExpect(jsonPath("$.first").exists())
                .andExpect(jsonPath("$.last").exists())
                .andExpect(jsonPath("$.empty").exists())
                .andExpect(jsonPath("$.links.self", containsString("/api/services")))
                .andExpect(jsonPath("$.links.first").exists())
                .andExpect(jsonPath("$.links.last").exists());
    }

    @Test
    void openApiDocs_areGenerated_withVersionHeaderAndErrorSchema() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.description", containsString("X-API-Version")))
                .andExpect(jsonPath("$.paths['/api/services'].get.parameters[?(@.name=='X-API-Version')]").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.ErrorResponse.properties.errorCode").exists())
                .andExpect(jsonPath("$.components.schemas.ErrorResponse.properties.traceId").exists());
    }
}
