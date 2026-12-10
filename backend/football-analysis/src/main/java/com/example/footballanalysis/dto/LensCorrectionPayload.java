package com.example.footballanalysis.dto;

import com.example.footballanalysis.model.db.LensCorrectionSettings;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;

public record LensCorrectionPayload(String model, List<Double> coefficients, double zoom) {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<Double>> DOUBLE_LIST = new TypeReference<>() {};

    public static LensCorrectionPayload from(LensCorrectionSettings settings) {
        try {
            List<Double> coefficients = settings.getLensCoefficients() == null || settings.getLensCoefficients().isBlank()
                    ? List.of()
                    : MAPPER.readValue(settings.getLensCoefficients(), DOUBLE_LIST);
            return new LensCorrectionPayload(
                    settings.getLensModel().name(),
                    coefficients,
                    settings.getLensZoom() != null ? settings.getLensZoom() : 1.0
            );
        } catch (IOException ex) {
            throw new IllegalStateException("Stored lens coefficients are not a JSON number array.", ex);
        }
    }
}
