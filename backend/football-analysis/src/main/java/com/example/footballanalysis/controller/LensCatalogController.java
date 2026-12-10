package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.responses.LensCatalogEntryResponse;
import com.example.footballanalysis.service.LensCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Lens catalog", description = "Lens catalog search")
@RestController
@RequestMapping(value = "/api/lens-catalog", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class LensCatalogController {

    private final LensCatalogService lensCatalogService;

    @Operation(summary = "Search the lens catalog")
    @GetMapping
    public ResponseEntity<Page<LensCatalogEntryResponse>> search(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(lensCatalogService.search(query, page, size));
    }
}
