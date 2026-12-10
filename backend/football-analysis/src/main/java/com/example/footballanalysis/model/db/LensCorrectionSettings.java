package com.example.footballanalysis.model.db;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Snapshot of the lens correction used for one match. Copied from the camera at upload time so
 * later camera edits or deletion never change how an existing match is processed.
 */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
public class LensCorrectionSettings {

    // The correction every match used before lens settings existed.
    private static final String LEGACY_COEFFICIENTS_JSON = "[0.12, -0.04, 0.08, -0.10]";
    private static final double LEGACY_ZOOM = 0.75;

    @Enumerated(EnumType.STRING)
    @Column(name = "lens_model", length = 20)
    private LensModelType lensModel;

    @Column(name = "lens_coefficients", columnDefinition = "TEXT")
    private String lensCoefficients;

    @Column(name = "lens_zoom")
    private Double lensZoom;

    @Column(name = "lens_camera_name", length = 500)
    private String lensCameraName;

    public LensCorrectionSettings(LensModelType lensModel, String lensCoefficients, Double lensZoom, String lensCameraName) {
        this.lensModel = lensModel;
        this.lensCoefficients = lensCoefficients;
        this.lensZoom = lensZoom;
        this.lensCameraName = lensCameraName;
    }

    public static LensCorrectionSettings legacyDefault() {
        return new LensCorrectionSettings(LensModelType.FISHEYE, LEGACY_COEFFICIENTS_JSON, LEGACY_ZOOM, null);
    }

    public static LensCorrectionSettings none() {
        return new LensCorrectionSettings(LensModelType.NONE, "[]", 1.0, null);
    }

    public static LensCorrectionSettings fromCamera(Camera camera) {
        return new LensCorrectionSettings(
                camera.getLensModel(),
                camera.getLensCoefficientsJson(),
                camera.getZoom(),
                camera.getDisplayName()
        );
    }
}
