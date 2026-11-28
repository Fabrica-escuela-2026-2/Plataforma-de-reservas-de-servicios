package com.udea.service_platform.modules.core.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Correlaciona cada peticion HTTP con un identificador unico ({@code traceId}):
 * lo publica en el {@link MDC} para que los logs y los payloads de error lo incluyan
 * y lo devuelve en la cabecera {@code X-Trace-Id}.
 *
 * <p>Filtro sin dependencias de negocio: solo SLF4J/MDC y servlet API, para que pueda
 * registrarse en cualquier slice de prueba sin beans adicionales.</p>
 *
 * <p>Si el cliente envia una cabecera {@code X-Trace-Id} con un formato seguro se
 * respeta (propagacion desde el frontend o desde un gateway); cualquier otro valor se
 * descarta y se genera uno nuevo, evitando inyectar contenido arbitrario en los logs.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** Clave MDC usada por los logs (ver logback-spring.xml) y por GlobalExceptionHandler. */
    public static final String MDC_KEY = "traceId";

    /** Cabecera devuelta al cliente para poder referenciar el traceId en soporte. */
    public static final String HEADER = "X-Trace-Id";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = resolveTraceId(request);
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** Cabecera entrante valida o identificador nuevo (32 hex). */
    static String resolveTraceId(HttpServletRequest request) {
        String incoming = request.getHeader(HEADER);
        if (incoming != null && SAFE_TRACE_ID.matcher(incoming).matches()) {
            return incoming;
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
