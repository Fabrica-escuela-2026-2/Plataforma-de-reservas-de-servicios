package com.udea.service_platform.modules.categories.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.udea.service_platform.modules.categories.dto.CategoriaRequest;
import com.udea.service_platform.modules.categories.dto.CategoriaResponse;
import com.udea.service_platform.modules.categories.service.CategoriaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Categorías", description = "Categorías de servicios.")
@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
public class CategoriaController {

    private final CategoriaService categoriaService;

    @Operation(summary = "Crear categoría")
    @PostMapping
    @PreAuthorize("hasAnyRole('PROVEEDOR','ADMIN')")
    public ResponseEntity<CategoriaResponse> createCategory(@Valid @RequestBody CategoriaRequest request) {
        CategoriaResponse response = categoriaService.createCategory(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Listar categorías")
    @GetMapping
    public ResponseEntity<List<CategoriaResponse>> getAllCategories() {
        return ResponseEntity.ok(categoriaService.getAllCategories());
    }
}
