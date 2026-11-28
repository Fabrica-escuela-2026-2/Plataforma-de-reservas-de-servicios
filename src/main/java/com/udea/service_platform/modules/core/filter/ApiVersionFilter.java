package com.udea.service_platform.modules.core.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Versionado de la API por cabecera ({@code X-API-Version}), seccion 3.1.
 *
 * <ul>
 *   <li>Si la cabecera falta o esta vacia se asume la version {@value #DEFAULT_VERSION}, de modo
 *       que el frontend actual (que no la envia) sigue funcionando sin cambios.</li>
 *   <li>La version resuelta se devuelve siempre en la cabecera {@code X-API-Version}.</li>
 *   <li>Una version no soportada se rechaza con 400 y el payload de error uniforme
 *       ({@code error}, {@code message}, {@code errorCode}, {@code traceId}, {@code details}).</li>
 *   <li>Si la version esta marcada como obsoleta ({@code app.api.deprecated-versions}) la respuesta
 *       incluye {@code Deprecation: true} y, si se configura, {@code Sunset} ({@code app.api.sunset},
 *       fecha HTTP).</li>
 * </ul>
 *
 * <p>Las rutas {@code /api/**} no cambian: la version viaja en la cabecera, no en la URL.
 * El filtro solo depende de la API servlet y SLF4J; el JSON de error se escribe a mano porque
 * este filtro se ejecuta antes del {@code DispatcherServlet} (y de {@code GlobalExceptionHandler}).</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiVersionFilter extends OncePerRequestFilter {

    /** Cabecera de version de contrato, documentada tambien en Swagger UI. */
    public static final String HEADER = "X-API-Version";

    /** Version asumida cuando el cliente no envia la cabecera. */
    public static final String DEFAULT_VERSION = "1";

    /** Codigo de error estable devuelto para versiones no soportadas. */
    public static final String CODE_UNSUPPORTED_VERSION = "UNSUPPORTED_API_VERSION";

    private static final int MAX_ECHO_LENGTH = 64;

    private final Set<String> supportedVersions;
    private final Set<String> deprecatedVersions;
    private final String sunset;

    public ApiVersionFilter(
            @Value("${app.api.supported-versions:1}") String supportedVersions,
            @Value("${app.api.deprecated-versions:}") String deprecatedVersions,
            @Value("${app.api.sunset:}") String sunset) {
        Set<String> supported = parse(supportedVersions);
        if (supported.isEmpty()) {
            supported = Set.of(DEFAULT_VERSION);
        }
        this.supportedVersions = supported;
        this.deprecatedVersions = parse(deprecatedVersions);
        this.sunset = sunset == null ? "" : sunset.trim();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requested = request.getHeader(HEADER);
        String version = (requested == null || requested.isBlank()) ? DEFAULT_VERSION : requested.trim();

        // El preflight CORS no lleva negociacion de version: se deja pasar con la version por defecto.
        boolean preflight = "OPTIONS".equalsIgnoreCase(request.getMethod());
        if (!preflight && !supportedVersions.contains(version)) {
            reject(response, version);
            return;
        }

        // Solo se devuelve un valor ya validado (o el por defecto): nunca texto arbitrario del cliente.
        String resolved = supportedVersions.contains(version) ? version : DEFAULT_VERSION;
        response.setHeader(HEADER, resolved);
        if (deprecatedVersions.contains(resolved)) {
            response.setHeader("Deprecation", "true");
            if (!sunset.isEmpty()) {
                response.setHeader("Sunset", sunset);
            }
        }
        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response, String requested) throws IOException {
        String shown = requested.length() > MAX_ECHO_LENGTH ? requested.substring(0, MAX_ECHO_LENGTH) : requested;
        String message = "Versión de API no soportada: '" + shown + "'. Versiones soportadas: "
                + String.join(", ", supportedVersions);
        String supportedJson = supportedVersions.stream()
                .map(v -> "\"" + jsonEscape(v) + "\"")
                .collect(Collectors.joining(","));
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);

        String body = "{"
                + "\"error\":\"" + jsonEscape(message) + "\","
                + "\"message\":\"" + jsonEscape(message) + "\","
                + "\"errorCode\":\"" + CODE_UNSUPPORTED_VERSION + "\","
                + "\"traceId\":" + (traceId == null ? "null" : "\"" + jsonEscape(traceId) + "\"") + ","
                + "\"details\":{\"requestedVersion\":\"" + jsonEscape(shown) + "\","
                + "\"supportedVersions\":[" + supportedJson + "]}"
                + "}";

        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setHeader(HEADER, DEFAULT_VERSION);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
    }

    private static Set<String> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(v -> !v.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Escapado minimo de JSON para los valores que se incrustan a mano en el payload. */
    static String jsonEscape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
