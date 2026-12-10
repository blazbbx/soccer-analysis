package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.requests.MedicalAgreementWithdrawalRequest;
import com.example.footballanalysis.model.requests.MedicalClubAcceptanceRequest;
import com.example.footballanalysis.model.requests.MedicalInPersonRequest;
import com.example.footballanalysis.model.requests.MedicalRejectionRequest;
import com.example.footballanalysis.model.requests.MedicalVerificationRequest;
import com.example.footballanalysis.model.requests.SetMedicalUploadRightRequest;
import com.example.footballanalysis.model.requests.SubmitMedicalCertificateRequest;
import com.example.footballanalysis.model.requests.UpdateClubMedicalSettingsRequest;
import com.example.footballanalysis.model.requests.UpdateTeamMedicalModeRequest;
import com.example.footballanalysis.model.responses.ClubMedicalAgreementResponse;
import com.example.footballanalysis.model.responses.ClubMedicalNoticeResponse;
import com.example.footballanalysis.model.responses.ClubMedicalSettingsResponse;
import com.example.footballanalysis.model.responses.ClubMedicalStatusResponse;
import com.example.footballanalysis.model.responses.MedicalFileResponse;
import com.example.footballanalysis.model.responses.MedicalStatusResponse;
import com.example.footballanalysis.model.responses.MedicalUploadResponse;
import com.example.footballanalysis.model.responses.MedicalUploadRightResponse;
import com.example.footballanalysis.model.responses.TeamMedicalStatusResponse;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.service.MedicalAgreementService;
import com.example.footballanalysis.service.MedicalCertificateService;
import com.example.footballanalysis.service.MedicalSettingsService;
import com.example.footballanalysis.service.MedicalView;
import com.example.footballanalysis.service.UserAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Sport medical certificates, the child's upload right, the club and team switches, and the club's signed data
 * processing agreement.
 */
@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class MedicalController {

    private final MedicalCertificateService medicalCertificateService;
    private final MedicalSettingsService medicalSettingsService;
    private final MedicalAgreementService medicalAgreementService;
    private final UserAccessService userAccessService;

    @PostMapping(value = "/player-profiles/{id}/medical-certificates", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalUploadResponse submit(
            @PathVariable UUID id,
            @RequestBody SubmitMedicalCertificateRequest request,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.submit(id, request, actor(jwt));
    }

    @PostMapping("/player-profiles/{id}/medical-certificates/{certificateId}/complete")
    public MedicalStatusResponse complete(
            @PathVariable UUID id,
            @PathVariable UUID certificateId,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.complete(id, certificateId, actor(jwt));
    }

    @GetMapping("/player-profiles/{id}/medical-certificates/{certificateId}/file")
    public MedicalFileResponse openFile(
            @PathVariable UUID id,
            @PathVariable UUID certificateId,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.openFile(id, certificateId, actor(jwt));
    }

    @DeleteMapping("/player-profiles/{id}/medical-certificates/{certificateId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(
            @PathVariable UUID id,
            @PathVariable UUID certificateId,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        medicalCertificateService.withdraw(id, certificateId, actor(jwt));
    }

    @PostMapping(value = "/player-profiles/{id}/medical/verification", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalStatusResponse verify(
            @PathVariable UUID id,
            @RequestBody MedicalVerificationRequest request,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.verify(id, request, actor(jwt));
    }

    @PostMapping(value = "/player-profiles/{id}/medical/rejection", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalStatusResponse reject(
            @PathVariable UUID id,
            @RequestBody MedicalRejectionRequest request,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.reject(id, request, actor(jwt));
    }

    @PostMapping(value = "/player-profiles/{id}/medical/in-person", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalStatusResponse submitInPerson(
            @PathVariable UUID id,
            @RequestBody MedicalInPersonRequest request,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.submitInPerson(id, request, actor(jwt));
    }

    /** The club tab's list, paged; {@code filter} is UNVERIFIED, EXPIRING, NOT_COMPETING, BANNED, RESULT_MISSING or MISSING. */
    @GetMapping("/clubs/{clubId}/medical-status")
    public ClubMedicalStatusResponse clubStatus(
            @PathVariable UUID clubId,
            @RequestParam(name = "filter", required = false) String filter,
            @RequestParam(name = "teamId", required = false) UUID teamId,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalCertificateService.clubStatus(clubId, filter, teamId, page, size, actor(jwt));
    }

    @GetMapping("/player-profiles/{id}/medical")
    public MedicalStatusResponse getStatus(
            @PathVariable UUID id,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.getStatus(id, actor(jwt));
    }

    @PutMapping(value = "/player-profiles/{id}/medical-upload-right", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalUploadRightResponse setUploadRight(
            @PathVariable UUID id,
            @Valid @RequestBody SetMedicalUploadRightRequest request,
            @RequestParam(name = "view", required = false) UserRole view,
            @AuthenticationPrincipal Jwt jwt) {
        MedicalView.set(view);
        return medicalCertificateService.setUploadRight(id, request, actor(jwt));
    }

    /** The family accepts one more club's notice, so that club sees the child's certificate. */
    @PostMapping(value = "/player-profiles/{id}/medical/club-acceptances", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalStatusResponse acceptClub(
            @PathVariable UUID id,
            @RequestBody MedicalClubAcceptanceRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalCertificateService.acceptClub(id, request, actor(jwt));
    }

    /** An adult player lets the parents see its sport medical data. */
    @PutMapping(value = "/me/medical/parent-access", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MedicalUploadRightResponse setParentAccess(
            @Valid @RequestBody SetMedicalUploadRightRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalCertificateService.setParentAccess(request, actor(jwt));
    }

    @GetMapping("/me/medical")
    public MedicalStatusResponse getMyStatus(@AuthenticationPrincipal Jwt jwt) {
        return medicalCertificateService.getMyStatus(actor(jwt));
    }

    @GetMapping("/teams/{teamId}/medical-status")
    public TeamMedicalStatusResponse teamStatus(@PathVariable UUID teamId, @AuthenticationPrincipal Jwt jwt) {
        return medicalCertificateService.teamStatus(teamId, actor(jwt));
    }

    @PutMapping(value = "/teams/{teamId}/medical-mode", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TeamMedicalStatusResponse setTeamMode(
            @PathVariable UUID teamId,
            @RequestBody UpdateTeamMedicalModeRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalSettingsService.updateTeamMode(teamId, request, actor(jwt));
    }

    @GetMapping("/clubs/{clubId}/medical-settings")
    public ClubMedicalSettingsResponse getClubSettings(@PathVariable UUID clubId, @AuthenticationPrincipal Jwt jwt) {
        return medicalSettingsService.getClubSettings(clubId, actor(jwt));
    }

    @PutMapping(value = "/clubs/{clubId}/medical-settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ClubMedicalSettingsResponse updateClubSettings(
            @PathVariable UUID clubId,
            @RequestBody UpdateClubMedicalSettingsRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalSettingsService.updateClubSettings(clubId, request, actor(jwt));
    }

    /** The club's privacy notice as a PDF, at most 5 MiB. It is not health data, so it goes through the server. */
    @PutMapping(value = "/clubs/{clubId}/medical-notice", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ClubMedicalSettingsResponse uploadClubNotice(
            @PathVariable UUID clubId,
            @RequestPart(name = "file", required = false) MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) throws IOException {
        return medicalSettingsService.uploadNotice(clubId, file == null ? null : file.getBytes(), actor(jwt));
    }

    @DeleteMapping("/clubs/{clubId}/medical-notice")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeClubNotice(@PathVariable UUID clubId, @AuthenticationPrincipal Jwt jwt) {
        medicalSettingsService.removeNotice(clubId, actor(jwt));
    }

    @GetMapping("/clubs/{clubId}/medical-notice")
    public ClubMedicalNoticeResponse getClubNotice(@PathVariable UUID clubId, @AuthenticationPrincipal Jwt jwt) {
        return medicalSettingsService.getNotice(clubId, actor(jwt));
    }

    /**
     * The platform admin uploads the club's signed data processing agreement (PDF, at most 5 MiB), which makes
     * collection available to the club.
     */
    @PostMapping(value = "/clubs/{clubId}/medical-agreements", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ClubMedicalAgreementResponse recordClubAgreement(
            @PathVariable UUID clubId,
            @RequestPart(name = "file", required = false) MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) throws IOException {
        return medicalAgreementService.record(clubId, file == null ? null : file.getBytes(), actor(jwt));
    }

    @GetMapping("/clubs/{clubId}/medical-agreements")
    public List<ClubMedicalAgreementResponse> clubAgreements(@PathVariable UUID clubId, @AuthenticationPrincipal Jwt jwt) {
        return medicalAgreementService.list(clubId, actor(jwt));
    }

    @GetMapping("/clubs/{clubId}/medical-agreements/{agreementId}/file")
    public MedicalFileResponse clubAgreementFile(
            @PathVariable UUID clubId,
            @PathVariable UUID agreementId,
            @AuthenticationPrincipal Jwt jwt) {
        return medicalAgreementService.file(clubId, agreementId, actor(jwt));
    }

    @PostMapping(value = "/clubs/{clubId}/medical-agreements/withdrawal", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawClubAgreement(
            @PathVariable UUID clubId,
            @RequestBody MedicalAgreementWithdrawalRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        medicalAgreementService.withdraw(clubId, request == null ? null : request.reason(), actor(jwt));
    }

    private User actor(Jwt jwt) {
        return userAccessService.resolveCurrentUser(jwt);
    }
}
