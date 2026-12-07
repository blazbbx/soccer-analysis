package com.example.footballanalysis.dto;

/**
 * Request to the goal-detection worker: it streams the raw video from {@code videoUrl}.
 * {@code lens} is the same correction the field detection gets, so goal and pitch corners share one pixel space.
 */
public record GoalDetectionStartMessage(
        String matchId,
        String videoUrl,
        LensCorrectionPayload lens
) {}
