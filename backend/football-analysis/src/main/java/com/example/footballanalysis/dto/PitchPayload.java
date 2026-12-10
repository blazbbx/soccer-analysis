package com.example.footballanalysis.dto;

import com.example.footballanalysis.model.db.PitchType;

public record PitchPayload(String type, double lengthInMeters, double widthInMeters, double goalWidthInMeters) {

    public static PitchPayload from(PitchType type) {
        return new PitchPayload(type.name(), type.lengthInMeters(), type.widthInMeters(), type.goalWidthInMeters());
    }
}
