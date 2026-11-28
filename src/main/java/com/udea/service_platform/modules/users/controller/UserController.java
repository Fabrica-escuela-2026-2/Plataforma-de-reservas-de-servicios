package com.udea.service_platform.modules.users.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.udea.service_platform.modules.core.security.UserDetailsImpl;
import com.udea.service_platform.modules.users.dto.*;
import com.udea.service_platform.modules.users.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Usuarios", description = "Registro, perfil y baja de cuentas.")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "Registrar usuario")
    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody UserRequest request) {
        UserResponse response = userService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Completar el perfil de proveedor")
    @PutMapping("/me/provider-onboarding")
    @PreAuthorize("hasRole('PROVEEDOR')")
    public ResponseEntity<UserProfileResponse> onboardProvider(
            @Valid @RequestBody ProviderOnboardingRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        UserProfileResponse response = userService.onboardProvider(userDetails.getIdUsuario(), request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Consultar mi perfil")
    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> getProfile(
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        UserProfileResponse response = userService.getProfile(userDetails.getIdUsuario());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Actualizar mi perfil")
    @PutMapping("/me")
    public ResponseEntity<UserProfileResponse> updateProfile(
            @Valid @RequestBody ProfileUpdateRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        UserProfileResponse response = userService.updateProfile(userDetails.getIdUsuario(), request);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Inactivar mi cuenta")
    @PatchMapping("/me/inactivate")
    public ResponseEntity<Map<String, String>> inactivateAccount(
            @Valid @RequestBody InactivarCuentaRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        userService.inactivateAccount(userDetails.getIdUsuario());
        return ResponseEntity.ok(Map.of("message", "Cuenta inactivada correctamente. Tu sesión fue cerrada."));
    }
}
