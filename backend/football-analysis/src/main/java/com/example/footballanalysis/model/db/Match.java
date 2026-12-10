package com.example.footballanalysis.model.db;

import com.example.footballanalysis.model.db.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "matches")
// The field-detection and goal-detection results arrive on two listener threads at about the same
// time; without this, the second save would write the first one's columns back with stale values.
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class Match implements Persistable<UUID> {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_team_id")
    private Team homeTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "away_team_id")
    private Team awayTeam;

    @Column(name = "away_team_name", length = 255)
    private String awayTeamName;

    // Who uploaded it – null until Keycloak was introduced
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by_user_id")
    private User uploadedBy;

    // Match metadata
    private LocalDateTime matchDate;  // when it was played
    private Integer homeScore;        // final score, filled in manually
    private Integer awayScore;
    @Column(name = "home_team_color", length = 100)
    private String homeTeamColor;
    @Column(name = "away_team_color", length = 100)
    private String awayTeamColor;
    @Column(name = "referee_color", length = 100)
    private String refereeColor;

    // MinIO / video data
    private String originalFileName;
    private String savedMinioFileName;
    private String hlsManifestUrl;    // set by the encoder worker
    private String trackingDataUrl;   // set by the ML worker

    // Field detection: defisheyed preview frame + corner polygon
    private String defishedImageUrl;

    @Column(name = "field_corners_json", columnDefinition = "TEXT")
    private String fieldCornersJson;

    // Goal detection: PENDING (asked) -> COMPLETED | FAILED (worker result) -> CONFIRMED (the user's
    // final list). goalsJson holds the worker's goals until confirmation, then the confirmed ones.
    private String goalDetectionStatus;

    @Column(name = "goals_json", columnDefinition = "TEXT")
    private String goalsJson;

    // React only looks at this one (UPLOADING, PREPROCESSING, AWAITING_CORNERS, PROCESSING, READY, ERROR)
    private String overallStatus;

    // When overallStatus last changed. The processing watchdog finds stuck matches by it.
    @Column(name = "status_changed_at")
    private LocalDateTime statusChangedAt;

    // Spring Boot uses these to track the background workers (PENDING, COMPLETED, FAILED)
    private String mlStatus;
    private String encodingStatus;
    private String fieldDetectionStatus;

    // Pitch, venue and lens snapshot. Nullable: matches created before these existed have none
    // and are read through the effective...() accessors.
    @Enumerated(EnumType.STRING)
    @Column(name = "pitch_type", length = 20)
    private PitchType pitchType;

    @Enumerated(EnumType.STRING)
    @Column(name = "venue_type", length = 20)
    private VenueType venueType;

    @Embedded
    private LensCorrectionSettings lensCorrection;

    // The snapshot above is what processing uses, so deleting the camera never changes an old match.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "camera_id")
    private Camera camera;

    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.statusChangedAt == null) {
            this.statusChangedAt = this.createdAt;
        }
    }

    /** Stamps {@link #statusChangedAt} when the status really changes, so every transition is timed. */
    public void setOverallStatus(String overallStatus) {
        if (!java.util.Objects.equals(this.overallStatus, overallStatus)) {
            this.statusChangedAt = LocalDateTime.now();
        }
        this.overallStatus = overallStatus;
    }

    @Override
    @Transient
    public boolean isNew() {
        return this.createdAt == null;
    }

    public PitchType effectivePitchType() {
        return pitchType != null ? pitchType : PitchType.FOOTBALL;
    }

    public VenueType effectiveVenueType() {
        return venueType != null ? venueType : VenueType.OUTDOOR;
    }

    public LensCorrectionSettings effectiveLensCorrection() {
        return lensCorrection != null && lensCorrection.getLensModel() != null
                ? lensCorrection
                : LensCorrectionSettings.legacyDefault();
    }

    public boolean isFullyProcessed() {
        return "COMPLETED".equals(this.mlStatus) && "COMPLETED".equals(this.encodingStatus);
    }
    
}