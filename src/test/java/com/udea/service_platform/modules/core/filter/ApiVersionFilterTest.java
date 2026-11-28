package com.udea.service_platform.modules.core.filter;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiVersionFilterTest {

    private final ApiVersionFilter filter = new ApiVersionFilter("1", "", "");

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private MockHttpServletResponse call(ApiVersionFilter f, MockHttpServletRequest request, AtomicBoolean chainCalled)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> chainCalled.set(true);
        f.doFilter(request, response, chain);
        return response;
    }

    @Test
    void defaultsToVersionOne_whenHeaderIsAbsent() throws Exception {
        AtomicBoolean called = new AtomicBoolean();
        MockHttpServletResponse response = call(filter, new MockHttpServletRequest("GET", "/api/services"), called);

        assertTrue(called.get(), "la peticion debe continuar por la cadena");
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
        assertEquals(200, response.getStatus());
    }

    @Test
    void defaultsToVersionOne_whenHeaderIsBlank() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(ApiVersionFilter.HEADER, "   ");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(filter, request, called);

        assertTrue(called.get());
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
    }

    @Test
    void echoesSupportedVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(ApiVersionFilter.HEADER, " 1 ");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(filter, request, called);

        assertTrue(called.get());
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
        assertNull(response.getHeader("Deprecation"));
        assertNull(response.getHeader("Sunset"));
    }

    @Test
    void rejectsUnsupportedVersion_withUniformErrorPayload() throws Exception {
        MDC.put(TraceIdFilter.MDC_KEY, "trace-test-123");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(ApiVersionFilter.HEADER, "2");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(filter, request, called);

        assertFalse(called.get(), "no debe llegar al controlador");
        assertEquals(400, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        String body = response.getContentAsString();
        assertEquals("UNSUPPORTED_API_VERSION", JsonPath.read(body, "$.errorCode"));
        assertEquals("trace-test-123", JsonPath.read(body, "$.traceId"));
        String error = JsonPath.read(body, "$.error");
        assertEquals(error, JsonPath.read(body, "$.message"), "error y message llevan el mismo texto");
        assertTrue(error.contains("'2'"));
        assertEquals("2", JsonPath.read(body, "$.details.requestedVersion"));
        assertEquals(List.of("1"), JsonPath.read(body, "$.details.supportedVersions"));
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
    }

    @Test
    void escapesHostileHeaderValueInErrorPayload() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/services");
        request.addHeader(ApiVersionFilter.HEADER, "\"}<script>\\");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(filter, request, called);

        assertEquals(400, response.getStatus());
        // El JSON debe seguir siendo valido y devolver el valor tal cual, sin romper la estructura.
        assertEquals("\"}<script>\\",
                JsonPath.read(response.getContentAsString(), "$.details.requestedVersion"));
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
    }

    @Test
    void emitsDeprecationAndSunsetHeaders_forDeprecatedVersion() throws Exception {
        ApiVersionFilter deprecating = new ApiVersionFilter("1,2", "1", "Wed, 01 Jul 2027 00:00:00 GMT");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse v1 = call(deprecating, new MockHttpServletRequest("GET", "/api/services"), called);

        assertTrue(called.get());
        assertEquals("true", v1.getHeader("Deprecation"));
        assertEquals("Wed, 01 Jul 2027 00:00:00 GMT", v1.getHeader("Sunset"));

        MockHttpServletRequest second = new MockHttpServletRequest("GET", "/api/services");
        second.addHeader(ApiVersionFilter.HEADER, "2");
        MockHttpServletResponse v2 = call(deprecating, second, new AtomicBoolean());
        assertEquals("2", v2.getHeader(ApiVersionFilter.HEADER));
        assertNull(v2.getHeader("Deprecation"), "la version vigente no esta obsoleta");
    }

    @Test
    void fallsBackToDefaultVersion_whenSupportedListIsEmpty() throws Exception {
        ApiVersionFilter misconfigured = new ApiVersionFilter("", "", "");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(misconfigured, new MockHttpServletRequest("GET", "/api/x"), called);

        assertTrue(called.get());
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
    }

    @Test
    void letsCorsPreflightThrough_evenWithUnknownVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/services");
        request.addHeader(ApiVersionFilter.HEADER, "9");
        AtomicBoolean called = new AtomicBoolean();

        MockHttpServletResponse response = call(filter, request, called);

        assertTrue(called.get());
        assertEquals(200, response.getStatus());
        assertEquals("1", response.getHeader(ApiVersionFilter.HEADER));
    }
}
