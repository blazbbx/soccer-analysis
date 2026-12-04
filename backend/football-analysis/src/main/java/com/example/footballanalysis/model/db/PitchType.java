package com.example.footballanalysis.model.db;

public enum PitchType {
    FUTSAL(40, 20, 3.0),
    SMALL_SIDED(60, 40, 5.0),
    FOOTBALL(105, 68, 7.32);

    private final double lengthInMeters;
    private final double widthInMeters;
    private final double goalWidthInMeters;

    PitchType(double lengthInMeters, double widthInMeters, double goalWidthInMeters) {
        this.lengthInMeters = lengthInMeters;
        this.widthInMeters = widthInMeters;
        this.goalWidthInMeters = goalWidthInMeters;
    }

    public double lengthInMeters() {
        return lengthInMeters;
    }

    public double widthInMeters() {
        return widthInMeters;
    }

    public double goalWidthInMeters() {
        return goalWidthInMeters;
    }
}
