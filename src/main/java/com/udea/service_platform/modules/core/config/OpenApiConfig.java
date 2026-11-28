package com.udea.service_platform.modules.core.config;

import com.udea.service_platform.modules.core.filter.ApiVersionFilter;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
    info = @Info(
        title = "Plataforma de Servicios API",
        version = "1.0",
        description = "Documentación de la API REST para la Plataforma de Reservas de Servicios.\n\n"
            + "**Versionado.** El contrato se versiona por cabecera: `X-API-Version: 1` (valor por defecto "
            + "si no se envía). Las rutas `/api/**` no cambian entre versiones. La versión resuelta se "
            + "devuelve siempre en la cabecera de respuesta `X-API-Version`; una versión no soportada se "
            + "rechaza con `400` y `errorCode = UNSUPPORTED_API_VERSION`.\n\n"
            + "**Compatibilidad hacia atrás.** Los cambios dentro de una versión son solo aditivos: nunca "
            + "se renombran ni eliminan claves existentes (`error`, `message`, `fields`, `jwt`, "
            + "`content`, `totalElements`, `number`, `size`, `totalPages`). Los campos nuevos "
            + "(`errorCode`, `traceId`, `details`, `links`, `refreshToken`) se agregan sin romper a los clientes.\n\n"
            + "**Obsolescencia.** Una versión marcada como obsoleta responde con las cabeceras `Deprecation: true` "
            + "y, si hay fecha de retiro, `Sunset: <fecha HTTP>`, antes de su retiro.\n\n"
            + "**Errores.** Todas las respuestas de error comparten el esquema `ErrorResponse` "
            + "(`error`, `message`, `errorCode`, `traceId`, `details`, `fields`). El `traceId` coincide "
            + "con la cabecera `X-Trace-Id` y con los logs del servidor.\n\n"
            + "**Paginación.** Las respuestas paginadas conservan las claves de Spring Data y agregan "
            + "`links` (`self`, `first`, `last` y, cuando aplica, `prev` y `next`)."
    ),
    security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
    name = "bearerAuth",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT"
)
public class OpenApiConfig {

    static final String ERROR_SCHEMA = "ErrorResponse";

    /**
     * Hace visible el versionado en Swagger UI (cabecera opcional {@code X-API-Version} en cada
     * operacion) y documenta el esquema uniforme de error como respuesta {@code default}.
     */
    @Bean
    public OpenApiCustomizer apiVersioningAndErrorCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents();
            if (components == null) {
                components = new Components();
                openApi.setComponents(components);
            }
            components.addSchemas(ERROR_SCHEMA, errorSchema());

            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(pathItem ->
                    pathItem.readOperations().forEach(operation -> {
                        addVersionHeader(operation);
                        addDefaultErrorResponse(operation);
                    }));
        };
    }

    private static void addVersionHeader(Operation operation) {
        boolean present = operation.getParameters() != null
                && operation.getParameters().stream()
                        .anyMatch(p -> ApiVersionFilter.HEADER.equalsIgnoreCase(p.getName()));
        if (present) {
            return;
        }
        StringSchema schema = new StringSchema();
        schema.setDefault(ApiVersionFilter.DEFAULT_VERSION);
        schema.setExample(ApiVersionFilter.DEFAULT_VERSION);

        HeaderParameter header = new HeaderParameter();
        header.setName(ApiVersionFilter.HEADER);
        header.setDescription("Versión del contrato de la API. Opcional: si se omite se usa la versión 1.");
        header.setRequired(false);
        header.setSchema(schema);
        operation.addParametersItem(header);
    }

    private static void addDefaultErrorResponse(Operation operation) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }
        if (responses.containsKey("default")) {
            return;
        }
        Schema<?> reference = new Schema<>();
        reference.set$ref("#/components/schemas/" + ERROR_SCHEMA);
        MediaType json = new MediaType();
        json.setSchema(reference);
        Content content = new Content();
        content.addMediaType("application/json", json);

        ApiResponse error = new ApiResponse();
        error.setDescription("Error (formato uniforme ErrorResponse).");
        error.setContent(content);
        responses.addApiResponse("default", error);
    }

    private static ObjectSchema errorSchema() {
        ObjectSchema fields = new ObjectSchema();
        fields.setDescription("Errores de validación por campo (solo en errores de validación).");
        fields.setAdditionalProperties(new StringSchema());

        ObjectSchema details = new ObjectSchema();
        details.setDescription("Contexto estructurado adicional del error (puede ser nulo).");

        ObjectSchema error = new ObjectSchema();
        error.setDescription("Payload de error uniforme. Las claves error, message y fields son históricas "
                + "y se conservan; errorCode, traceId y details son aditivas.");
        error.addProperty("error", text("Mensaje legible del error (clave histórica).", "El recurso no existe"));
        error.addProperty("message", text("Mismo mensaje que error (compatibilidad).", "El recurso no existe"));
        error.addProperty("errorCode", text("Código estable para el cliente.", "RESOURCE_NOT_FOUND"));
        error.addProperty("traceId", text("Identificador de correlación (cabecera X-Trace-Id).",
                "3f2a9c1e5b7d4e8f9a0b1c2d3e4f5a6b"));
        error.addProperty("details", details);
        error.addProperty("fields", fields);
        return error;
    }

    private static StringSchema text(String description, String example) {
        StringSchema schema = new StringSchema();
        schema.setDescription(description);
        schema.setExample(example);
        return schema;
    }
}
