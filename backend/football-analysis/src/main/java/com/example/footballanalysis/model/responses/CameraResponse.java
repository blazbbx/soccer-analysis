package com.example.footballanalysis.model.responses;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record CameraResponse(
        UUID id,
        String displayName,
        String lensModel,
        List<Double> lensCoefficients,
        double zoom,
        UUID catalogEntryId,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
        LocalDateTime createdAt
) {
}
