package com.example.footballanalysis.model.db;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "lens_catalog_entries")
@Getter
@Setter
@NoArgsConstructor
public class LensCatalogEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 200)
    private String slug;

    @Column(nullable = false, length = 200)
    private String maker;

    @Column(nullable = false, length = 300)
    private String model;

    /** Comma-joined camera names, kept for searching. */
    @Column(name = "camera_names", length = 1000)
    private String cameraNames;

    @Enumerated(EnumType.STRING)
    @Column(name = "lens_model", nullable = false, length = 20)
    private LensModelType lensModel;

    @Column(name = "coefficients_json", nullable = false, length = 500)
    private String coefficientsJson;

    @Column(nullable = false)
    private double zoom;

    @Column(nullable = false, length = 30)
    private String source;
}
