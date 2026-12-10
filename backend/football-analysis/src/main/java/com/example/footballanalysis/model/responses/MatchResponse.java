package com.example.footballanalysis.model.responses;

import com.example.footballanalysis.model.Corner;
import com.example.footballanalysis.model.Goal;
import com.example.footballanalysis.model.db.PitchType;
import com.example.footballanalysis.model.db.VenueType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record MatchResponse(
        UUID id,
        // Csapatok
        UUID homeTeamId,
        String homeTeamName,
        UUID awayTeamId,
        String awayTeamName,
        // Meccs metaadatok
        String homeTeamColor,
        String awayTeamColor,
        String refereeColor,
        LocalDateTime matchDate,
        Integer homeScore,
        Integer awayScore,
        // Videó
        String originalFileName,
        String hlsManifestUrl,
        String trackingDataUrl,
        // Field detection
        String defishedImageUrl,
        List<Corner> fieldCorners,
        String fieldDetectionStatus,
        // Goal detection: PENDING | COMPLETED | FAILED | CONFIRMED (null for matches that predate it).
        // goals = the worker's detections until the user confirms, then the confirmed list.
        String goalDetectionStatus,
        List<Goal> goals,
        // Státuszok
        String overallStatus,
        String mlStatus,
        String encodingStatus,
        LocalDateTime createdAt,
        // Pitch and lens
        PitchType pitchType,
        VenueType venueType,
        double pitchLengthInMeters,
        double pitchWidthInMeters,
        String lensCameraName,
        boolean lensCorrected
) {}
