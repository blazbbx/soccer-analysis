package com.example.footballanalysis.model.requests;

import java.util.UUID;

/** The family accepts this club's privacy notice for the child; {@code acknowledged} must be true. */
public record MedicalClubAcceptanceRequest(UUID clubId, Boolean acknowledged) {}
