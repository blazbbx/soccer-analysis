package com.example.footballanalysis.dto;

import com.example.footballanalysis.model.Corner;
import com.example.footballanalysis.model.Goal;

import java.util.List;

// A standard Java Record. It will automatically serialize into clean JSON.
public record VideoProcessingStartMessage(
        String bucketName,
        String fileName,
        String action,
        String matchId,
        List<Corner> corners,
        String homeTeamColor,
        String awayTeamColor,
        String refereeColor,
        LensCorrectionPayload lens,
        PitchPayload pitch,
        String venue,
        // The goals the user confirmed (0-2). The ML worker takes the goal lines from them; a side
        // without a confirmed goal falls back to the middle of that short side.
        List<Goal> goals
) {}
