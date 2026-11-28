package com.udea.service_platform.modules.core.hateoas;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageLinksResponseAdviceTest {

    private final PageLinksResponseAdvice advice = new PageLinksResponseAdvice();

    private static PageImpl<String> page(int number, int size, long total) {
        return new PageImpl<>(List.of("a", "b"), PageRequest.of(number, size), total);
    }

    @Test
    void middlePage_hasSelfFirstPrevNextAndLast() {
        PageWithLinks<String> wrapped =
                PageLinksResponseAdvice.wrap(page(1, 2, 7), URI.create("/api/services?q=spa&page=1&size=2"));

        Map<String, String> links = wrapped.getLinks();
        assertEquals("/api/services?q=spa&page=1&size=2", links.get("self"));
        assertEquals("/api/services?q=spa&page=0&size=2", links.get("first"));
        assertEquals("/api/services?q=spa&page=0&size=2", links.get("prev"));
        assertEquals("/api/services?q=spa&page=2&size=2", links.get("next"));
        assertEquals("/api/services?q=spa&page=3&size=2", links.get("last"));
        assertEquals(List.of("a", "b"), wrapped.getPage().getContent());
    }

    @Test
    void firstPage_hasNoPrev_andLastPage_hasNoNext() {
        Map<String, String> first =
                PageLinksResponseAdvice.wrap(page(0, 2, 7), URI.create("/api/notifications")).getLinks();
        assertFalse(first.containsKey("prev"));
        assertTrue(first.containsKey("next"));
        assertEquals("/api/notifications?page=0&size=2", first.get("self"));

        Map<String, String> last =
                PageLinksResponseAdvice.wrap(page(3, 2, 7), URI.create("/api/notifications?page=3")).getLinks();
        assertTrue(last.containsKey("prev"));
        assertFalse(last.containsKey("next"));
        assertEquals("/api/notifications?page=3&size=2", last.get("last"));
    }

    @Test
    void emptyPage_stillExposesSelfFirstAndLast() {
        PageImpl<String> empty = new PageImpl<>(List.of(), PageRequest.of(0, 10), 0);

        Map<String, String> links = PageLinksResponseAdvice.wrap(empty, URI.create("/api/services")).getLinks();

        assertEquals("/api/services?page=0&size=10", links.get("self"));
        assertEquals("/api/services?page=0&size=10", links.get("last"));
        assertFalse(links.containsKey("prev"));
        assertFalse(links.containsKey("next"));
    }

    @Test
    void beforeBodyWrite_wrapsPagesForJson_andLeavesOtherBodiesUntouched() {
        PageImpl<String> body = page(0, 2, 2);
        var request = new org.springframework.http.server.ServletServerHttpRequest(
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/services"));

        Object wrapped = advice.beforeBodyWrite(body, null, MediaType.APPLICATION_JSON, null, request, null);
        assertTrue(wrapped instanceof PageWithLinks);
        assertNotNull(((PageWithLinks<?>) wrapped).getLinks().get("self"));

        Object plain = Map.of("k", "v");
        assertSame(plain, advice.beforeBodyWrite(plain, null, MediaType.APPLICATION_JSON, null, request, null));
        assertSame(body, advice.beforeBodyWrite(body, null, MediaType.TEXT_PLAIN, null, request, null));
    }
}
