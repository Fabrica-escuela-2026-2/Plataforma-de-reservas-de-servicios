package com.udea.service_platform.modules.core.exception;

import com.udea.service_platform.modules.core.security.JwtUtil;
import com.udea.service_platform.modules.users.controller.AuthController;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Candado de contrato de errores (Fase 0): el frontend Astro
 * ({@code frontend-service-platform/src/services/api.ts}) y las pruebas existentes
 * consumen las claves historicas {@code error}, {@code fields} y {@code message}.
 * Si alguna de ellas desapareciera o se renombrara, estas pruebas fallarian antes
 * que el resto de la suite.
 *
 * <p>Pruebas standalone y rapidas: sin contexto Spring ni base de datos.</p>
 */
class ErrorContractLockTest {

    @RestController
    static class ContractController {

        @GetMapping("/contract/not-found")
        void notFound() {
            throw new ResourceNotFoundException("La reserva no existe");
        }

        @GetMapping("/contract/forbidden")
        void forbidden() {
            throw new ForbiddenOperationException("Solo los clientes pueden agendar citas");
        }

        @GetMapping("/contract/conflict")
        void conflict() {
            throw new ConflictException("Ya existe un recurso con ese nombre");
        }

        @PostMapping("/contract/validate")
        void validate(@Valid @RequestBody Payload payload) {
            // solo valida el cuerpo
        }

        public record Payload(@NotBlank(message = "El nombre es obligatorio") String nombre) {
        }
    }

    private MockMvc mockMvc() {
        return MockMvcBuilders.standaloneSetup(new ContractController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void resourceNotFound_keepsErrorKeyWithOriginalMessage() throws Exception {
        mockMvc().perform(get("/contract/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("La reserva no existe"));
    }

    @Test
    void forbidden_keepsErrorKeyWithOriginalMessage() throws Exception {
        mockMvc().perform(get("/contract/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Solo los clientes pueden agendar citas"));
    }

    @Test
    void conflict_keepsErrorKeyWithOriginalMessage() throws Exception {
        mockMvc().perform(get("/contract/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ya existe un recurso con ese nombre"));
    }

    @Test
    void validationError_keepsErrorAndFieldsKeys() throws Exception {
        mockMvc().perform(post("/contract/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Error de validación"))
                .andExpect(jsonPath("$.fields.nombre").value("El nombre es obligatorio"));
    }

    @Test
    void authUnauthorized_keepsMessageKey() throws Exception {
        AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("bad credentials"));

        AuthController authController = new AuthController(authenticationManager, mock(JwtUtil.class));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(authController).build();

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"alguien@test.com\",\"password\":\"clave\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Correo o contraseña inválidos"));
    }
}
