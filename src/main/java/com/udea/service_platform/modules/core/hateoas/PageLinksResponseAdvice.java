package com.udea.service_platform.modules.core.hateoas;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HATEOAS ligero y aditivo (seccion 3.1): cualquier respuesta JSON cuyo cuerpo sea una
 * {@link Page} se envuelve en {@link PageWithLinks}, que conserva todas las claves originales
 * y agrega {@code links} ({@code self}, {@code first}, {@code last} y, cuando aplica,
 * {@code prev} / {@code next}).
 *
 * <p>Los enlaces son relativos (ruta + query de la peticion actual con {@code page} y {@code size}
 * reemplazados) para que sigan siendo validos detras del proxy de Render.</p>
 */
@RestControllerAdvice
public class PageLinksResponseAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body,
                                  MethodParameter returnType,
                                  MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request,
                                  ServerHttpResponse response) {
        if (!(body instanceof Page<?> page) || !isJson(selectedContentType)) {
            return body;
        }
        return wrap(page, request.getURI());
    }

    static <T> PageWithLinks<T> wrap(Page<T> page, URI requestUri) {
        int number = page.getNumber();
        int size = page.getSize();

        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", link(requestUri, number, size));
        links.put("first", link(requestUri, 0, size));
        if (page.hasPrevious()) {
            links.put("prev", link(requestUri, number - 1, size));
        }
        if (page.hasNext()) {
            links.put("next", link(requestUri, number + 1, size));
        }
        links.put("last", link(requestUri, Math.max(page.getTotalPages() - 1, 0), size));
        return new PageWithLinks<>(page, links);
    }

    private static boolean isJson(MediaType contentType) {
        return contentType != null
                && (MediaType.APPLICATION_JSON.isCompatibleWith(contentType)
                || contentType.getSubtype().endsWith("+json"));
    }

    private static String link(URI requestUri, int page, int size) {
        return UriComponentsBuilder.newInstance()
                .path(requestUri.getRawPath())
                .query(requestUri.getRawQuery())
                .replaceQueryParam("page", page)
                .replaceQueryParam("size", size)
                .build()
                .toUriString();
    }
}
