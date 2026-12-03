package com.example.footballanalysis.model.db;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Single-row table (id = 1) recording which catalog file was last imported. */
@Entity
@Table(name = "lens_catalog_versions")
@Getter
@Setter
@NoArgsConstructor
public class LensCatalogVersion {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    @Column(name = "lensfun_version", length = 50)
    private String lensfunVersion;

    /** SHA-256 (hex) of the imported catalog file bytes. */
    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "imported_at")
    private LocalDateTime importedAt;
}
