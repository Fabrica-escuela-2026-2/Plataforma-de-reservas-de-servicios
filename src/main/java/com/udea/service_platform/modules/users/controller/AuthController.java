package com.udea.service_platform.modules.users.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.udea.service_platform.modules.core.exception.InvalidRefreshTokenException;
import com.udea.service_platform.modules.core.security.AuthSessionService;
import com.udea.service_platform.modules.core.security.JwtUtil;
import com.udea.service_platform.modules.core.security.UserDetailsImpl;
import com.udea.service_platform.modules.users.dto.LoginRequest;
import com.udea.service_platform.modules.users.dto.LoginResponse;
import com.udea.service_platform.modules.users.dto.RefreshTokenRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Autenticación", description = "Inicio de sesión, renovación y cierre de sesión con tokens JWT.")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    // Opcional (ObjectProvider): sin el servicio de sesion el login funciona como antes.
    private final ObjectProvider<AuthSessionService> sessionServiceProvider;

    @Autowired
    public AuthController(AuthenticationManager authenticationManager,
                          JwtUtil jwtUtil,
                          ObjectProvider<AuthSessionService> sessionServiceProvider) {
        this.authenticationManager = authenticationManager;
        this.jwtUtil = jwtUtil;
        this.sessionServiceProvider = sessionServiceProvider;
    }

    public AuthController(AuthenticationManager authenticationManager, JwtUtil jwtUtil) {
        this(authenticationManager, jwtUtil, null);
    }

    @Operation(summary = "Iniciar sesión",
            description = "Devuelve el JWT (`jwt`) y un `refreshToken` de un solo uso. Tras 5 intentos fallidos "
                    + "en 15 minutos el correo se bloquea temporalmente (429 con cabecera Retry-After).")
    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        AuthSessionService sessions = sessions();
        String correo = request.getCorreo();
        if (sessions != null) {
            sessions.assertLoginAllowed(correo);
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(correo, request.getPassword())
            );

            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();

            if (sessions != null) {
                sessions.recordLoginSuccess(correo);
                return ResponseEntity.ok(sessions.openSession(userDetails));
            }

            String jwt = jwtUtil.generateToken(
                    userDetails.getCorreo(),
                    userDetails.getIdUsuario(),
                    userDetails.getRol()
            );

            LoginResponse response = LoginResponse.builder()
                    .jwt(jwt)
                    .idUsuario(userDetails.getIdUsuario())
                    .nombre(userDetails.getNombre())
                    .correo(userDetails.getCorreo())
                    .rol(userDetails.getRol())
                    .build();

            return ResponseEntity.ok(response);

        } catch (DisabledException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "La cuenta está inactiva"));
        } catch (BadCredentialsException | UsernameNotFoundException e) {
            if (sessions != null) {
                sessions.recordLoginFailure(correo);
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Correo o contraseña inválidos"));
        }
    }

    @Operation(summary = "Renovar sesión",
            description = "Canjea un refresh token (un solo uso) por un nuevo `jwt` y un nuevo `refreshToken`. "
                    + "Un token ya usado, vencido o revocado responde 401 con `errorCode = INVALID_REFRESH_TOKEN`.")
    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        AuthSessionService sessions = sessions();
        if (sessions == null) {
            throw new InvalidRefreshTokenException();
        }
        return ResponseEntity.ok(sessions.refresh(request.getRefreshToken()));
    }

    @Operation(summary = "Cerrar sesión",
            description = "Requiere el access token. Revoca su `jti` y los refresh tokens del usuario; el token "
                    + "revocado responde 401 aunque no haya expirado. El cuerpo con `refreshToken` es opcional.")
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) RefreshTokenRequest request) {
        AuthSessionService sessions = sessions();
        if (sessions != null) {
            String accessToken = (authorization != null && authorization.startsWith("Bearer "))
                    ? authorization.substring(7) : null;
            sessions.logout(accessToken, request == null ? null : request.getRefreshToken());
        }
        return ResponseEntity.ok(Map.of("message", "Sesión cerrada"));
    }

    private AuthSessionService sessions() {
        return sessionServiceProvider == null ? null : sessionServiceProvider.getIfAvailable();
    }
}
