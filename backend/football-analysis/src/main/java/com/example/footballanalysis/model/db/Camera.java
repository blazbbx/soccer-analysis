package com.example.footballanalysis.model.db;

import com.example.footballanalysis.model.db.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "cameras",
        indexes = {
                @Index(name = "idx_camera_owner", columnList = "owner_id"),
                @Index(name = "ux_camera_owner_catalog_entry", columnList = "owner_id, catalog_entry_id", unique = true)
        }
)
@Getter
@Setter
@NoArgsConstructor
public class Camera {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "display_name", nullable = false, length = 500)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "lens_model", nullable = false, length = 20)
    private LensModelType lensModel;

    @Column(name = "lens_coefficients_json", nullable = false, length = 500)
    private String lensCoefficientsJson;

    @Column(nullable = false)
    private double zoom;

    /** The lens catalog entry this camera was copied from, if any. */
    @Column(name = "catalog_entry_id")
    private UUID catalogEntryId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
