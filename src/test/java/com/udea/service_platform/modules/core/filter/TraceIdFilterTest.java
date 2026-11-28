package com.udea.service_platform.modules.core.filter;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    private static final FilterChain NO_OP = (request, response) -> {
        // no-op
    };

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void generatesTraceId_whenClientDoesNotSendOne() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcDuringChain = new AtomicReference<>();
        FilterChain capturingChain = (req, res) -> mdcDuringChain.set(MDC.get(TraceIdFilter.MDC_KEY));

        filter.doFilter(request, response, capturingChain);

        String header = response.getHeader(TraceIdFilter.HEADER);
        assertEquals(32, header.length(), "se espera un id de 32 caracteres hexadecimales");
        assertEquals(header, mdcDuringChain.get(), "el MDC debe llevar el traceId durante la cadena de filtros");
        assertNull(MDC.get(TraceIdFilter.MDC_KEY), "el MDC se limpia al terminar la peticion");
    }

    @Test
    void reusesIncomingTraceId_whenFormatIsSafe() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(TraceIdFilter.HEADER, "abc-123-DEF_456");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, NO_OP);

        assertEquals("abc-123-DEF_456", response.getHeader(TraceIdFilter.HEADER));
    }

    @Test
    void replacesIncomingTraceId_whenFormatIsUnsafe() throws Exception {
        String hostile = "valor con espacios y <script>";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(TraceIdFilter.HEADER, hostile);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, NO_OP);

        String header = response.getHeader(TraceIdFilter.HEADER);
        assertNotEquals(hostile, header, "no debe propagar una cabecera no segura a los logs");
        assertTrue(header.matches("[a-f0-9]{32}"), "genera un id hex valido, obtenido: " + header);
    }

    @Test
    void echoesHeaderOnResponse_forClientCorrelation() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, NO_OP);

        String header = response.getHeader(TraceIdFilter.HEADER);
        assertTrue(header != null && !header.isBlank(), "toda respuesta debe llevar X-Trace-Id");
        assertFalse(header.contains(" "), "el traceId generado no contiene espacios");
    }
}
