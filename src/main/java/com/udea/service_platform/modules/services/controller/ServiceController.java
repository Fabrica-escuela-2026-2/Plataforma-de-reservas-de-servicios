package com.udea.service_platform.modules.services.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.udea.service_platform.modules.core.security.UserDetailsImpl;
import com.udea.service_platform.modules.services.dto.AforoRequest;
import com.udea.service_platform.modules.services.dto.ServiceRequest;
import com.udea.service_platform.modules.services.dto.ServiceResponse;
import com.udea.service_platform.modules.services.service.ServiceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@Tag(name = "Servicios", description = "Catálogo público y gestión de servicios del proveedor.")
@RestController
@RequestMapping("/api/services")
@RequiredArgsConstructor
public class ServiceController {

    private final ServiceService serviceService;

    @Operation(summary = "Crear servicio")
    @PostMapping
    @PreAuthorize("hasRole('PROVEEDOR')")
    public ResponseEntity<ServiceResponse> createService(
            @Valid @RequestBody ServiceRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        ServiceResponse response = serviceService.createService(request, userDetails.getIdUsuario());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Actualizar servicio")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PROVEEDOR')")
    public ResponseEntity<ServiceResponse> updateService(
            @PathVariable Long id,
            @Valid @RequestBody ServiceRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        ServiceResponse response = serviceService.updateService(id, request, userDetails.getIdUsuario());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Inactivar servicio")
    @PatchMapping("/{id}/inactivate")
    @PreAuthorize("hasRole('PROVEEDOR')")
    public ResponseEntity<ServiceResponse> inactivateService(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        ServiceResponse response = serviceService.inactivateService(id, userDetails.getIdUsuario());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Actualizar aforo del servicio")
    @PatchMapping("/{id}/aforo")
    @PreAuthorize("hasRole('PROVEEDOR')")
    public ResponseEntity<ServiceResponse> updateAforo(
            @PathVariable Long id,
            @RequestBody AforoRequest request,
            @AuthenticationPrincipal UserDetailsImpl userDetails) {
        ServiceResponse response = serviceService.updateAforo(
                id, request.getAforo(), userDetails.getIdUsuario());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Catálogo público de servicios")
    @GetMapping
    public ResponseEntity<Page<ServiceResponse>> getPublicCatalog(
            @RequestParam(required = false) Long providerId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Page<ServiceResponse> catalog = serviceService.getPublicCatalog(
                providerId, category, minPrice, maxPrice, PageRequest.of(page, size));
        return ResponseEntity.ok(catalog);
    }
}
