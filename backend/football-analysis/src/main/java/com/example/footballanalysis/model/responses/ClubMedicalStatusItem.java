package com.example.footballanalysis.model.responses;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One child on the club's sport medical list: every ON team of the club, each child once. The result flags are what
 * the paper says, shown only with the status sentence. {@code hasFile} only where this club asks for the file.
 * {@code entryAllowed}: the club's own entry (in person or upload) goes through now. False while the club cannot
 * collect, and while the family has not accepted the club but the child has a certificate, which the server refuses
 * with 409 {@code club_not_accepted}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ClubMedicalStatusItem(
        UUID profileId,
        String firstName,
        String lastName,
        List<UUID> teamIds,
        String status,
        String result,
        Boolean resultAllowsTraining,
        Boolean resultAllowsCompeting,
        LocalDate validUntil,
        Integer daysRemaining,
        boolean verified,
        UUID certificateId,
        Boolean hasFile,
        boolean fileRequired,
        boolean entryAllowed
) {}
