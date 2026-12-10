package com.example.footballanalysis.model.responses;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The child's sport medical state. Fields a caller may not see stay null and are left out:
 * a coach gets only the date and the light, and a profile that does not need a certificate
 * returns {@code required: false} (plus the current file's id to the parent).
 * Only the player's own {@code /me/medical} carries {@code profileId}: the upload and file endpoints need it.
 * {@code notices} are the requiring clubs' privacy notices, shown next to the acknowledgement; not to the coach.
 * {@code resultAllowsTraining} and {@code resultAllowsCompeting} are what the paper says, not a permission: they come
 * only with {@code status}, and are shown only with its sentence. {@code fileRequired}: the next submission needs
 * the redacted copy; {@code fileRequestedNext}: it does, but the current row is date-only and stays valid until it ends.
 * {@code coachFileAccess}: a club asking for the file lets the coach open it now.
 * {@code adult} and {@code parentAccessAllowed} come only on the player's own {@code /me/medical}.
 * {@code seenBy}: the clubs that see the certificate now (requiring, ready and accepted), and {@code clubsAwaitingAcceptance}:
 * requiring, ready clubs whose notice the family has not accepted yet, each with its law and notice; both only to the
 * parent and the child's own account. {@code acceptancePending}: only to a club admin or a coach, true while the family
 * has not accepted its club, so it sees no certificate.
 * {@code entryAllowed}: only to a club admin or a coach, whether its own entry (upload or in person) goes through now:
 * false while the family has not accepted its club and the child already has a certificate, which the server refuses
 * with 409 {@code club_not_accepted}.
 * {@code submissionOpen}: a new certificate can be submitted now, because a requiring club is ready: for the parent and
 * the child any requiring club, for a club admin or a coach its own club.
 * {@code verifyMethod}: only to a coach who sees an unverified certificate, the method its verification takes
 * ({@code ORIGINAL} or {@code FILE}): from the file only where the certificate has one and the coach's club asks for it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Builder(toBuilder = true)
public record MedicalStatusResponse(
        boolean required,
        String status,
        String result,
        Boolean resultAllowsTraining,
        Boolean resultAllowsCompeting,
        LocalDate validUntil,
        Integer daysRemaining,
        UUID certificateId,
        Boolean hasFile,
        Instant submittedAt,
        String submittedByFirstName,
        String submittedByLastName,
        String submittedByRole,
        List<MedicalHistoryItemResponse> history,
        Boolean canUploadMedical,
        UUID profileId,
        List<MedicalNoticeItem> notices,
        Boolean fileRequired,
        Boolean fileRequestedNext,
        Boolean verified,
        Instant verifiedAt,
        String verifiedByFirstName,
        String verifiedByLastName,
        String verifiedByRole,
        String verificationMethod,
        Boolean coachFileAccess,
        Boolean adult,
        Boolean parentAccessAllowed,
        String rejectionReason,
        Instant rejectedAt,
        String rejectedByRole,
        List<MedicalNoticeItem> seenBy,
        List<MedicalNoticeItem> clubsAwaitingAcceptance,
        Boolean acceptancePending,
        Boolean entryAllowed,
        Boolean submissionOpen,
        String verifyMethod
) {
    public static MedicalStatusResponse notRequired() {
        return builder().required(false).build();
    }
}
