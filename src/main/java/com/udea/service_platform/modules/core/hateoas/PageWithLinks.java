package com.udea.service_platform.modules.core.hateoas;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.data.domain.Page;

import java.util.Map;

/**
 * Envoltorio aditivo de una pagina: el JSON de la {@link Page} original se serializa
 * <strong>sin cambios</strong> (via {@link JsonUnwrapped}: {@code content}, {@code totalElements},
 * {@code number}, {@code size}, {@code totalPages}, {@code first}, {@code last}, {@code empty}...)
 * y se anade la clave {@code links} con los enlaces de navegacion.
 *
 * <p>Es la alternativa ligera a {@code spring-boot-starter-hateoas}, que no se incorpora para
 * no alterar el contrato JSON ni el tamano de la imagen (Render 512 MB).</p>
 */
public class PageWithLinks<T> {

    private final Page<T> page;
    private final Map<String, String> links;

    public PageWithLinks(Page<T> page, Map<String, String> links) {
        this.page = page;
        this.links = links;
    }

    @JsonUnwrapped
    public Page<T> getPage() {
        return page;
    }

    public Map<String, String> getLinks() {
        return links;
    }
}
