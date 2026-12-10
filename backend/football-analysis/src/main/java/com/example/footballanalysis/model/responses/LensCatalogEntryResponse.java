package com.example.footballanalysis.model.responses;

import java.util.List;
import java.util.UUID;

public record LensCatalogEntryResponse(
        UUID id,
        String slug,
        String maker,
        String model,
        List<String> cameraNames,
        String lensModel,
        List<Double> coefficients,
        double zoom,
        String source
) {
}
