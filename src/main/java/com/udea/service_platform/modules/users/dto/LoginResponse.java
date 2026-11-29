package com.udea.service_platform.modules.users.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoginResponse {

    private String jwt;
    private Long idUsuario;
    private String nombre;
    private String correo;
    private String rol;

    /** Aditivo: token opaco de un solo uso para renovar la sesion en /api/auth/refresh. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String refreshToken;
}
