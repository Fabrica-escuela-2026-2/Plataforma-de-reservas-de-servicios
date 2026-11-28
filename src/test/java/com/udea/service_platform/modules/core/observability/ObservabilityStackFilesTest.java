package com.udea.service_platform.modules.core.observability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guarda la coherencia del stack local de observabilidad (3.3) sin necesitar Docker:
 * el dashboard de Grafana es JSON valido con los paneles exigidos y Prometheus apunta
 * al endpoint que expone la aplicacion.
 */
class ObservabilityStackFilesTest {

    private static final Path DASHBOARD = Path.of("observability/grafana/dashboards/service-platform.json");
    private static final Path PROMETHEUS = Path.of("observability/prometheus/prometheus.yml");
    private static final Path DATASOURCE =
            Path.of("observability/grafana/provisioning/datasources/prometheus.yml");

    @Test
    void dashboard_isValidJson_withRequiredPanels() throws Exception {
        JsonNode dashboard = new ObjectMapper().readTree(Files.readString(DASHBOARD));

        assertEquals("service-platform", dashboard.get("uid").asText());

        List<String> expressions = new ArrayList<>();
        dashboard.get("panels").forEach(panel ->
                panel.get("targets").forEach(target -> expressions.add(target.get("expr").asText())));
        String all = String.join("\n", expressions);

        assertTrue(all.contains("http_server_requests_seconds_count"), "tasa de peticiones HTTP");
        assertTrue(all.contains("histogram_quantile(0.95"), "latencia p95");
        assertTrue(all.contains("status=~\"4..\"") && all.contains("status=~\"5..\""), "errores 4xx y 5xx");
        assertTrue(all.contains("jvm_memory_used_bytes"), "memoria JVM");
        assertTrue(all.contains("hikaricp_connections_active"), "conexiones HikariCP");
    }

    @Test
    void dashboard_panelsUseProvisionedPrometheusDatasource() throws Exception {
        JsonNode dashboard = new ObjectMapper().readTree(Files.readString(DASHBOARD));
        String datasource = Files.readString(DATASOURCE);

        assertTrue(datasource.contains("uid: prometheus"));
        dashboard.get("panels").forEach(panel ->
                assertEquals("prometheus", panel.get("datasource").get("uid").asText(),
                        "panel sin datasource provisionado: " + panel.get("title").asText()));
    }

    @Test
    void prometheus_scrapesActuatorEndpoint() throws Exception {
        String config = Files.readString(PROMETHEUS);

        assertTrue(config.contains("metrics_path: /actuator/prometheus"));
        assertTrue(config.contains("app:8080"));
    }
}
