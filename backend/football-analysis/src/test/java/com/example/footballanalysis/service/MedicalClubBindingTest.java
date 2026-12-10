package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.AppException;
import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.MedicalCertificate;
import com.example.footballanalysis.model.db.MedicalClubAcceptance;
import com.example.footballanalysis.model.db.MedicalClubAcceptanceId;
import com.example.footballanalysis.model.db.MedicalEvidence;
import com.example.footballanalysis.model.db.MedicalMode;
import com.example.footballanalysis.model.db.MedicalResult;
import com.example.footballanalysis.model.db.MedicalSubmitterRole;
import com.example.footballanalysis.model.db.PlayerParentId;
import com.example.footballanalysis.model.db.PlayerProfile;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.TeamRoster;
import com.example.footballanalysis.model.db.TeamRosterId;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.model.requests.MedicalClubAcceptanceRequest;
import com.example.footballanalysis.model.requests.MedicalInPersonRequest;
import com.example.footballanalysis.model.requests.MedicalRejectionRequest;
import com.example.footballanalysis.model.requests.MedicalVerificationRequest;
import com.example.footballanalysis.model.requests.SubmitMedicalCertificateRequest;
import com.example.footballanalysis.model.responses.MedicalNoticeItem;
import com.example.footballanalysis.model.responses.MedicalStatusResponse;
import com.example.footballanalysis.repository.AuditEventRepository;
import com.example.footballanalysis.repository.MedicalCertificateRepository;
import com.example.footballanalysis.repository.MedicalClubAcceptanceRepository;
import com.example.footballanalysis.repository.PlayerParentRepository;
import com.example.footballanalysis.repository.PlayerProfileRepository;
import com.example.footballanalysis.repository.TeamMembershipQuery;
import com.example.footballanalysis.repository.TeamRepository;
import com.example.footballanalysis.repository.TeamRosterRepository;
import com.example.footballanalysis.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The certificate belongs to the child; a requiring club that is ready sees it once the family accepted its notice
 * (docs/tervek/sportorvosi-egyszerusites.md, 6. szelet), with the real {@link MedicalAccessService} and
 * {@link MedicalRequirementService}. Anna plays in Kék FC and Piros SE; both teams collect. Whether a club is ready is
 * switched per test.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MedicalClubBindingTest {

    private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");
    private static final LocalDate UNTIL = LocalDate.of(2027, 5, 3);

    @Mock private MedicalCertificateRepository certificateRepository;
    @Mock private MedicalClubAcceptanceRepository acceptanceRepository;
    @Mock private PlayerProfileRepository playerProfileRepository;
    @Mock private PlayerParentRepository playerParentRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamRosterRepository teamRosterRepository;
    @Mock private TeamMembershipQuery teamMembershipQuery;
    @Mock private UserRepository userRepository;
    @Mock private UserAccessService userAccessService;
    @Mock private MedicalFileStore fileStore;
    @Mock private MedicalStorageGuard storageGuard;
    @Mock private MedicalCompliance compliance;
    @Mock private AuditEventService auditEventService;
    @Mock private AuditEventRepository auditEventRepository;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private EntityManager entityManager;

    private MedicalCertificateService service;
    private PlayerProfile anna;
    private Club kek;
    private Club piros;
    private Team kekTeam;
    private Team pirosTeam;
    private User parent;
    private User kekAdmin;
    private User pirosAdmin;
    private User kekCoach;
    private User pirosCoach;
    /** The repository's one current row, and the last pending upload. */
    private MedicalCertificate current;
    private MedicalCertificate pending;
    /** The repository's acceptances. */
    private final Set<MedicalClubAcceptanceId> acceptances = new HashSet<>();
    /** The saved acceptance rows, as the repository would keep them. */
    private final java.util.Map<MedicalClubAcceptanceId, MedicalClubAcceptance> acceptanceRows = new java.util.HashMap<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneId.of("Europe/Budapest"));
        MedicalRequirementService requirement = new MedicalRequirementService(teamRosterRepository, playerProfileRepository,
                certificateRepository, entityManager, clock, compliance);
        MedicalAccessService access = new MedicalAccessService(userAccessService, playerParentRepository, teamMembershipQuery,
                requirement, playerProfileRepository, new MedicalAgePolicy(clock), acceptanceRepository);
        service = new MedicalCertificateService(certificateRepository, playerProfileRepository, teamRepository,
                teamRosterRepository, teamMembershipQuery, userRepository, userAccessService, access, requirement, fileStore,
                storageGuard, compliance, auditEventService, auditEventRepository, acceptanceRepository, clock, transactionManager);

        anna = new PlayerProfile();
        anna.setId(UUID.randomUUID());
        when(playerProfileRepository.findById(anna.getId())).thenReturn(Optional.of(anna));
        when(playerProfileRepository.findByIdForUpdate(anna.getId())).thenReturn(Optional.of(anna));

        kek = club("Kék FC");
        piros = club("Piros SE");
        kekTeam = team(kek);
        pirosTeam = team(piros);
        when(teamRosterRepository.findWithTeamAndClubByProfileIdIn(anyCollection()))
                .thenReturn(List.of(roster(kekTeam), roster(pirosTeam)));
        when(compliance.isClubReady(kek)).thenReturn(true);
        when(compliance.isClubReady(piros)).thenReturn(false);

        parent = user(UserRole.PARENT);
        when(playerParentRepository.existsById(new PlayerParentId(parent.getId(), anna.getId()))).thenReturn(true);
        kekAdmin = clubAdmin(kek);
        pirosAdmin = clubAdmin(piros);
        kekCoach = coach(kekTeam);
        pirosCoach = coach(pirosTeam);

        when(certificateRepository.findCurrentByProfileId(anna.getId()))
                .thenAnswer(call -> Optional.ofNullable(current).filter(MedicalCertificate::isCurrent));
        when(certificateRepository.findCurrentByProfileIdIn(anyCollection()))
                .thenAnswer(call -> current != null && current.isCurrent() ? List.of(current) : List.of());
        when(certificateRepository.findById(any())).thenAnswer(call -> java.util.stream.Stream.of(current, pending)
                .filter(row -> row != null && row.getId().equals(call.getArgument(0))).findFirst());
        when(fileStore.uploadUrl(anyString(), anyString(), anyLong())).thenReturn("http://minio/put");
        when(fileStore.size(any())).thenReturn(Optional.of(1000L));
        when(fileStore.firstBytes(any(), eq(8))).thenReturn(Optional.of(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}));
        when(certificateRepository.findHistoryByProfileId(anna.getId())).thenReturn(List.of());
        when(certificateRepository.findPendingByProfileId(anna.getId())).thenReturn(List.of());
        when(certificateRepository.save(any())).thenAnswer(call -> keep(call.getArgument(0)));
        when(certificateRepository.saveAndFlush(any())).thenAnswer(call -> keep(call.getArgument(0)));
        when(acceptanceRepository.save(any())).thenAnswer(call -> {
            MedicalClubAcceptance acceptance = call.getArgument(0);
            acceptances.add(acceptance.getId());
            acceptanceRows.put(acceptance.getId(), acceptance);
            return acceptance;
        });
        when(acceptanceRepository.findEarliestAcceptedAt(any(), anyCollection())).thenAnswer(call -> acceptanceRows.values().stream()
                .filter(row -> row.getId().getPlayerProfileId().equals(call.getArgument(0))
                        && call.<java.util.Collection<UUID>>getArgument(1).contains(row.getId().getClubId()))
                .map(MedicalClubAcceptance::getAcceptedAt)
                .min(java.util.Comparator.naturalOrder())
                .orElse(null));
        when(certificateRepository.findLatestHistoryByProfileId(anna.getId()))
                .thenAnswer(call -> Optional.ofNullable(current).filter(row -> !row.isCurrent()));
        when(acceptanceRepository.findClubIdsByProfileId(any())).thenAnswer(call -> acceptances.stream()
                .filter(id -> id.getPlayerProfileId().equals(call.getArgument(0)))
                .map(MedicalClubAcceptanceId::getClubId)
                .collect(Collectors.toSet()));
        when(acceptanceRepository.findAcceptedProfileIds(any(), anyCollection())).thenAnswer(call -> acceptances.stream()
                .filter(id -> id.getClubId().equals(call.getArgument(0))
                        && call.<java.util.Collection<UUID>>getArgument(1).contains(id.getPlayerProfileId()))
                .map(MedicalClubAcceptanceId::getPlayerProfileId)
                .collect(Collectors.toSet()));
    }

    // ---------------------------------------------------------------- submit

    @Test
    void aClubThatIsNotReadyDoesNotHoldUpTheOtherAndSeesNothing() {
        submitByParent();

        verify(auditEventService).record(eq("MEDICAL_CERTIFICATE_SUBMITTED"), eq(parent.getId()), eq("MEDICAL_CERTIFICATE"),
                eq(current.getId().toString()), eq("profileId=" + anna.getId() + ",evidence=DATE_ONLY,notices=" + kek.getId() + ":2"));

        MedicalStatusResponse status = service.getStatus(anna.getId(), parent);
        assertThat(status.notices()).extracting(MedicalNoticeItem::clubId).containsExactly(kek.getId());
        assertThat(status.seenBy()).extracting(MedicalNoticeItem::clubId).containsExactly(kek.getId());
        assertThat(status.clubsAwaitingAcceptance()).isEmpty();

        assertThat(service.getStatus(anna.getId(), kekAdmin).status()).isEqualTo("UNVERIFIED");
        assertThat(service.getStatus(anna.getId(), kekCoach).status()).isEqualTo("UNVERIFIED");
        assertCode(() -> service.getStatus(anna.getId(), pirosAdmin), "error.auth.forbidden");
        assertCode(() -> service.getStatus(anna.getId(), pirosCoach), "error.auth.forbidden");
    }

    @Test
    void withoutAnyReadyClubNothingCanBeSubmitted() {
        when(compliance.isClubReady(kek)).thenReturn(false);

        assertCode(this::submitByParent, "error.medical.club_not_ready");
        verify(certificateRepository, never()).save(any());
    }

    @Test
    void theFamilysSubmissionAcceptsEveryReadyClubWhoseNoticeItShowed() {
        when(compliance.isClubReady(piros)).thenReturn(true);

        submitByParent();

        assertThat(acceptances).containsExactlyInAnyOrder(
                new MedicalClubAcceptanceId(anna.getId(), kek.getId()), new MedicalClubAcceptanceId(anna.getId(), piros.getId()));
        assertThat(service.getStatus(anna.getId(), pirosAdmin).status()).isEqualTo("UNVERIFIED");
    }

    @Test
    void onlyTheReadyClubsTeamsDecideTheFileMode() {
        // Only Piros SE asks for the copy, and it is not ready: the date is enough.
        pirosTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        assertThat(service.getStatus(anna.getId(), parent).fileRequired()).isFalse();
        submitByParent();
        assertThat(current.getEvidence()).isEqualTo(MedicalCertificate.Evidence.DATE_ONLY);

        when(compliance.isClubReady(piros)).thenReturn(true);
        assertThat(service.getStatus(anna.getId(), parent).fileRequired()).isTrue();
        // The stricter mode wins for everyone: there is one certificate per child.
        assertThat(service.getStatus(anna.getId(), kekAdmin).fileRequired()).isTrue();
    }

    @Test
    void completeNeedsAReadyClubAtTheEnd() {
        kekTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        uploadByParent();
        service.complete(anna.getId(), pending.getId(), parent);
        assertThat(current.getId()).isEqualTo(pending.getId());

        uploadByParent();
        when(compliance.isClubReady(kek)).thenReturn(false);
        MedicalCertificate stuck = pending;
        assertCode(() -> service.complete(anna.getId(), stuck.getId(), parent), "error.medical.club_not_ready");
        assertThat(stuck.isPending()).isTrue();
    }

    // ---------------------------------------------------------------- acceptance

    @Test
    void aClubThatBecomesReadySeesTheCertificateOnlyAfterTheFamilyAcceptsIt() {
        submitByParent();
        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), kekAdmin);
        when(compliance.isClubReady(piros)).thenReturn(true);

        MedicalStatusResponse waiting = service.getStatus(anna.getId(), pirosAdmin);
        assertThat(waiting.status()).isEqualTo("MISSING");
        assertThat(waiting.certificateId()).isNull();
        assertThat(waiting.acceptancePending()).isTrue();
        assertThat(service.getStatus(anna.getId(), pirosCoach).acceptancePending()).isTrue();
        MedicalStatusResponse family = service.getStatus(anna.getId(), parent);
        assertThat(family.seenBy()).extracting(MedicalNoticeItem::clubId).containsExactly(kek.getId());
        assertThat(family.clubsAwaitingAcceptance()).extracting(MedicalNoticeItem::clubId).containsExactly(piros.getId());

        // Only the family accepts, and only with the notice confirmed.
        assertCode(() -> service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(piros.getId(), true), pirosAdmin),
                "error.auth.forbidden");
        assertCode(() -> service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(piros.getId(), false), parent),
                "error.medical.acknowledgement_required");
        assertCode(() -> service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(UUID.randomUUID(), true), parent),
                "error.medical.club_not_awaiting");

        MedicalStatusResponse accepted = service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(piros.getId(), true), parent);

        assertThat(accepted.seenBy()).extracting(MedicalNoticeItem::clubId).containsExactly(kek.getId(), piros.getId());
        assertThat(accepted.clubsAwaitingAcceptance()).isEmpty();
        MedicalStatusResponse pirosView = service.getStatus(anna.getId(), pirosAdmin);
        assertThat(pirosView.status()).isEqualTo("VALID");
        assertThat(pirosView.verifiedByRole()).isEqualTo("CLUB_ADMIN");
        assertThat(pirosView.acceptancePending()).isFalse();
        verify(auditEventService).record(eq("MEDICAL_CLUB_ACCEPTED"), eq(parent.getId()), eq("PLAYER_PROFILE"),
                eq(anna.getId().toString()), eq("profileId=" + anna.getId() + ",notice=" + piros.getId() + ":2"));
    }

    @Test
    void aClubThatIsNotAcceptedCannotActOnTheCertificateOrReplaceIt() {
        submitByParent();
        when(compliance.isClubReady(piros)).thenReturn(true);

        assertCode(() -> service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), pirosCoach),
                "error.auth.forbidden");
        assertCode(() -> service.withdraw(anna.getId(), current.getId(), pirosAdmin), "error.auth.forbidden");
        assertCode(() -> service.submitInPerson(anna.getId(), new MedicalInPersonRequest("IDEIGLENESEN_ELTILTVA", UNTIL, true), pirosCoach),
                "error.medical.club_not_accepted");
        assertThat(current.isCurrent()).isTrue();
        assertThat(current.isVerified()).isFalse();
    }

    @Test
    void aClubsFirstEntryAcceptsTheEnteringClubOnly() {
        when(compliance.isClubReady(piros)).thenReturn(true);

        service.submitInPerson(anna.getId(), new MedicalInPersonRequest("VERSENYEZHET", UNTIL, true), kekCoach);

        assertThat(current.isVerified()).isTrue();
        assertThat(acceptances).containsExactly(new MedicalClubAcceptanceId(anna.getId(), kek.getId()));
        assertThat(service.getStatus(anna.getId(), kekAdmin).status()).isEqualTo("VALID");
        assertThat(service.getStatus(anna.getId(), pirosAdmin).acceptancePending()).isTrue();
    }

    @Test
    void aBanEnteredByOneClubReachesEveryAcceptedClub() {
        when(compliance.isClubReady(piros)).thenReturn(true);
        submitByParent();
        MedicalCertificate old = current;

        service.submitInPerson(anna.getId(), new MedicalInPersonRequest("IDEIGLENESEN_ELTILTVA", UNTIL, true), kekCoach);

        assertThat(old.getSupersededAt()).isEqualTo(NOW);
        assertThat(service.getStatus(anna.getId(), pirosAdmin).status()).isEqualTo("SUSPENDED");
        assertThat(service.getStatus(anna.getId(), kekAdmin).status()).isEqualTo("SUSPENDED");
    }

    @Test
    void aCoachOfAClubThatIsNotReadyCannotEnter() {
        assertCode(() -> service.submitInPerson(anna.getId(), new MedicalInPersonRequest("VERSENYEZHET", UNTIL, true), pirosCoach),
                "error.auth.forbidden");
        assertThat(current).isNull();
    }

    // ---------------------------------------------------------------- what a club sees

    @Test
    void aClubSeesTheCurrentCertificateButNoHistory() {
        MedicalCertificate old = row();
        old.setSupersededAt(NOW.minusSeconds(60));
        when(certificateRepository.findHistoryByProfileId(anna.getId())).thenReturn(List.of(old));
        submitByParent();

        assertThat(service.getStatus(anna.getId(), parent).history()).hasSize(1);
        assertThat(service.getStatus(anna.getId(), kekAdmin).history()).isEmpty();
        assertThat(service.getStatus(anna.getId(), kekAdmin).certificateId()).isEqualTo(current.getId());
    }

    @Test
    void aClubThatIsNoLongerReadySeesNothingUntilItIsReadyAgain() {
        submitByParent();
        when(compliance.isClubReady(kek)).thenReturn(false);

        assertCode(() -> service.getStatus(anna.getId(), kekAdmin), "error.auth.forbidden");
        assertCode(() -> service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), kekCoach),
                "error.auth.forbidden");
        assertCode(() -> service.withdraw(anna.getId(), current.getId(), kekAdmin), "error.auth.forbidden");
        // The row stays: the club still requires the certificate, so nothing is withdrawn.
        assertThat(current.isCurrent()).isTrue();

        when(compliance.isClubReady(kek)).thenReturn(true);
        assertThat(service.getStatus(anna.getId(), kekAdmin).status()).isEqualTo("UNVERIFIED");
    }

    @Test
    void theTeamListShowsTheLightOnlyForAReadyAcceptedClub() {
        submitByParent();
        when(teamRepository.findById(kekTeam.getId())).thenReturn(Optional.of(kekTeam));
        when(teamRepository.findById(pirosTeam.getId())).thenReturn(Optional.of(pirosTeam));
        when(teamRosterRepository.findProfileIdsByTeamId(any())).thenReturn(List.of(anna.getId()));

        assertThat(service.teamStatus(kekTeam.getId(), kekAdmin).items().get(0).status()).isEqualTo("UNVERIFIED");
        assertThat(service.teamStatus(pirosTeam.getId(), pirosAdmin).items().get(0).status()).isEqualTo("MISSING");

        when(compliance.isClubReady(piros)).thenReturn(true);
        assertThat(service.teamStatus(pirosTeam.getId(), pirosAdmin).items().get(0).status()).isEqualTo("MISSING");
        service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(piros.getId(), true), parent);
        assertThat(service.teamStatus(pirosTeam.getId(), pirosAdmin).items().get(0).status()).isEqualTo("UNVERIFIED");
    }

    @Test
    void aClubThatIsNotReadyIsToldItCannotCollectAndItsListShowsNoCertificate() {
        submitByParent();
        when(teamRepository.findByClub_Id(piros.getId())).thenReturn(List.of(pirosTeam));
        when(teamRepository.findByClub_Id(kek.getId())).thenReturn(List.of(kekTeam));
        when(teamRosterRepository.findProfileIdsByTeamId(any())).thenReturn(List.of(anna.getId()));
        when(playerProfileRepository.findAllById(anyCollection())).thenReturn(List.of(anna));

        var pirosList = service.clubStatus(piros.getId(), null, null, null, null, pirosAdmin);
        assertThat(pirosList.ready()).isFalse();
        assertThat(pirosList.page().items()).extracting(item -> item.status()).containsExactly("MISSING");
        var kekList = service.clubStatus(kek.getId(), null, null, null, null, kekAdmin);
        assertThat(kekList.ready()).isTrue();
        assertThat(kekList.page().items()).extracting(item -> item.status()).containsExactly("UNVERIFIED");

        assertThat(service.getStatus(anna.getId(), kekAdmin).submissionOpen()).isTrue();
        assertThat(service.getStatus(anna.getId(), kekCoach).submissionOpen()).isTrue();
        assertThat(service.getStatus(anna.getId(), parent).submissionOpen()).isTrue();

        when(compliance.isClubReady(kek)).thenReturn(false);
        assertThat(service.getStatus(anna.getId(), parent).submissionOpen()).isFalse();
    }

    @Test
    void theClubListOffersAnEntryOnlyWhereTheServerTakesIt() {
        when(teamRepository.findByClub_Id(piros.getId())).thenReturn(List.of(pirosTeam));
        when(teamRepository.findByClub_Id(kek.getId())).thenReturn(List.of(kekTeam));
        when(teamRosterRepository.findProfileIdsByTeamId(any())).thenReturn(List.of(anna.getId()));
        when(playerProfileRepository.findAllById(anyCollection())).thenReturn(List.of(anna));

        // A club that cannot collect: no entry.
        assertThat(service.clubStatus(piros.getId(), null, null, null, null, pirosAdmin).page().items().get(0).entryAllowed()).isFalse();

        // Ready, not accepted, no certificate yet: the first one may be entered.
        when(compliance.isClubReady(piros)).thenReturn(true);
        assertThat(service.clubStatus(piros.getId(), null, null, null, null, pirosAdmin).page().items().get(0).entryAllowed()).isTrue();

        // The family submits while only Kék FC is ready: Piros SE is not accepted and the child has a certificate now.
        when(compliance.isClubReady(piros)).thenReturn(false);
        submitByParent();
        when(compliance.isClubReady(piros)).thenReturn(true);
        var pirosItem = service.clubStatus(piros.getId(), null, null, null, null, pirosAdmin).page().items().get(0);
        assertThat(pirosItem.status()).isEqualTo("MISSING");
        assertThat(pirosItem.entryAllowed()).isFalse();
        assertCode(() -> service.submitInPerson(anna.getId(), new MedicalInPersonRequest("VERSENYEZHET", UNTIL, true), pirosAdmin),
                "error.medical.club_not_accepted");

        var kekItem = service.clubStatus(kek.getId(), null, null, null, null, kekAdmin).page().items().get(0);
        assertThat(kekItem.status()).isEqualTo("UNVERIFIED");
        assertThat(kekItem.entryAllowed()).isTrue();
    }

    @Test
    void aCoachWhoseClubAsksForTheDateOnlyChecksThePaperAndACoachWithoutFileAccessCannotVerifyTheFile() {
        // Piros SE asks for the redacted copy, Kék FC for the date only; the row has a file and both clubs are accepted.
        when(compliance.isClubReady(piros)).thenReturn(true);
        pirosTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        current = row();
        current.setObjectKey("medical/" + anna.getId() + "/" + current.getId());
        accept(kek);
        accept(piros);

        // Piros SE's coach has no file access, so it cannot verify this row at all.
        assertCode(() -> service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "FILE"), pirosCoach),
                "error.auth.forbidden");

        // Kék FC's coach checks the paper; the file is Piros SE's business.
        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), kekCoach);
        assertThat(current.getVerificationMethod()).isEqualTo(MedicalCertificate.VerificationMethod.ORIGINAL);
    }

    @Test
    void aClubAdminsStatusReadsTheRosterAFewTimes() {
        when(compliance.isClubReady(piros)).thenReturn(true);
        current = row();
        accept(kek);
        org.mockito.Mockito.clearInvocations(teamRosterRepository);

        assertThat(service.getStatus(anna.getId(), kekAdmin).certificateId()).isEqualTo(current.getId());

        // Each access check reads the roster once.
        int reads = org.mockito.Mockito.mockingDetails(teamRosterRepository).getInvocations().size();
        assertThat(reads).isLessThanOrEqualTo(8);
    }

    // ---------------------------------------------------------------- the chosen hat

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theChosenHatDecidesWhatAUserWithTwoHatsSees() {
        submitByParent();
        when(compliance.isClubReady(piros)).thenReturn(true);
        // Coach in Kék FC, which the family accepted; club admin of Piros SE, which it did not.
        User both = user(UserRole.COACH);
        TestHats.grant(both, UserRole.CLUB_ADMIN);
        when(userAccessService.hasHat(both, UserRole.COACH)).thenReturn(true);
        when(userAccessService.hasHat(both, UserRole.CLUB_ADMIN)).thenReturn(true);
        when(teamMembershipQuery.isCoachOnTeam(both.getId(), kekTeam.getId())).thenReturn(true);
        when(userAccessService.isClubAdmin(both, piros.getId())).thenReturn(true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));

        // Without a view the club admin hat wins, as before.
        assertThat(service.getStatus(anna.getId(), both).acceptancePending()).isTrue();

        MedicalView.set(UserRole.COACH);
        MedicalStatusResponse asCoach = service.getStatus(anna.getId(), both);
        assertThat(asCoach.status()).isEqualTo("UNVERIFIED");
        assertThat(asCoach.acceptancePending()).isFalse();
        assertThat(asCoach.verifyMethod()).isEqualTo("ORIGINAL");
        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), both);
        assertThat(current.getVerifiedByRole()).isEqualTo(MedicalSubmitterRole.COACH);

        MedicalView.set(UserRole.CLUB_ADMIN);
        MedicalStatusResponse asClubAdmin = service.getStatus(anna.getId(), both);
        assertThat(asClubAdmin.status()).isEqualTo("MISSING");
        assertThat(asClubAdmin.acceptancePending()).isTrue();
        assertCode(() -> service.submitInPerson(anna.getId(), new MedicalInPersonRequest("VERSENYEZHET", UNTIL, true), both),
                "error.medical.club_not_accepted");

        // A view the user does not use for this child opens nothing.
        MedicalView.set(UserRole.FAN);
        assertCode(() -> service.getStatus(anna.getId(), both), "error.auth.forbidden");
    }

    @Test
    void aCoachVerifiesACertificateWithoutAFileFromThePaperEvenWhereTheTeamAsksForOne() {
        submitByParent();
        kekTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        kek.setMedicalCoachFileAccess(true);

        assertThat(service.getStatus(anna.getId(), kekCoach).verifyMethod()).isEqualTo("ORIGINAL");
        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), kekCoach);
        assertThat(current.isVerified()).isTrue();
        assertThat(service.getStatus(anna.getId(), kekCoach).verifyMethod()).isNull();

        uploadByParent();
        service.complete(anna.getId(), pending.getId(), parent);
        assertThat(service.getStatus(anna.getId(), kekCoach).verifyMethod()).isEqualTo("FILE");
    }

    // ---------------------------------------------------------------- review of PR 13

    @Test
    void aClubEntryKeepsTheFamilysAcceptanceRecord() {
        submitByParent();
        MedicalClubAcceptanceId kekId = new MedicalClubAcceptanceId(anna.getId(), kek.getId());
        MedicalClubAcceptance familys = acceptanceRows.get(kekId);
        assertThat(familys.getAcceptedByUserId()).isEqualTo(parent.getId());

        service.submitInPerson(anna.getId(), new MedicalInPersonRequest("IDEIGLENESEN_ELTILTVA", UNTIL, true), kekCoach);

        assertThat(acceptanceRows.get(kekId)).isSameAs(familys);
        assertThat(acceptanceRows.get(kekId).getAcceptedByUserId()).isEqualTo(parent.getId());
        verify(acceptanceRepository, times(1)).save(any());
    }

    @Test
    void theFamilysNewSubmissionStillRefreshesItsAcceptance() {
        submitByParent();
        submitByParent();

        verify(acceptanceRepository, times(2)).save(any());
    }

    @Test
    void aClubAdminVerifiesThroughTheAcceptedClubEvenIfAnotherOfItsClubsAsksForTheFile() {
        // Kék FC (accepted) asks for the date only; Piros SE (ready, not accepted) asks for the file. The row has one.
        when(compliance.isClubReady(piros)).thenReturn(true);
        pirosTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        current = row();
        current.setObjectKey("medical/" + anna.getId() + "/" + current.getId());
        accept(kek);
        User both = user(UserRole.CLUB_ADMIN);
        when(userAccessService.hasHat(both, UserRole.CLUB_ADMIN)).thenReturn(true);
        when(userAccessService.isClubAdmin(both, kek.getId())).thenReturn(true);
        when(userAccessService.isClubAdmin(both, piros.getId())).thenReturn(true);

        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), both);

        assertThat(current.getVerificationMethod()).isEqualTo(MedicalCertificate.VerificationMethod.ORIGINAL);
        assertThat(current.getVerifiedByRole()).isEqualTo(MedicalSubmitterRole.CLUB_ADMIN);
    }

    @Test
    void aCoachOfAnAcceptedAndANotAcceptedClubIsOfferedThePaperCheck() {
        when(compliance.isClubReady(piros)).thenReturn(true);
        pirosTeam.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        piros.setMedicalCoachFileAccess(true);
        current = row();
        current.setObjectKey("medical/" + anna.getId() + "/" + current.getId());
        accept(kek);
        when(teamMembershipQuery.isCoachOnTeam(kekCoach.getId(), pirosTeam.getId())).thenReturn(true);

        assertThat(service.getStatus(anna.getId(), kekCoach).verifyMethod()).isEqualTo("ORIGINAL");
        service.verify(anna.getId(), new MedicalVerificationRequest("VERSENYEZHET", UNTIL, "ORIGINAL"), kekCoach);
        assertThat(current.isVerified()).isTrue();
    }

    @Test
    void theClubThatRejectedACertificateSeesWhy() {
        submitByParent();

        MedicalStatusResponse afterReject = service.reject(anna.getId(),
                new MedicalRejectionRequest("VERSENYEZHET", UNTIL, "ORIGINAL", "ILLEGIBLE"), kekAdmin);

        assertThat(afterReject.status()).isEqualTo("MISSING");
        assertThat(afterReject.rejectionReason()).isEqualTo("ILLEGIBLE");
        assertThat(afterReject.rejectedByRole()).isEqualTo("CLUB_ADMIN");
        assertThat(afterReject.rejectedAt()).isEqualTo(NOW);
        assertThat(afterReject.history()).isEmpty();
        assertThat(service.getStatus(anna.getId(), kekAdmin).rejectionReason()).isEqualTo("ILLEGIBLE");

        // A club the family has not accepted learns nothing about it.
        when(compliance.isClubReady(piros)).thenReturn(true);
        assertThat(service.getStatus(anna.getId(), pirosAdmin).rejectionReason()).isNull();

        // Nor does a club the family accepts only after the rejection: it never saw that paper. The family still sees why.
        MedicalClubAcceptance later = new MedicalClubAcceptance();
        later.setId(new MedicalClubAcceptanceId(anna.getId(), piros.getId()));
        later.setAcceptedAt(NOW.plusSeconds(60));
        later.setAcceptedByUserId(parent.getId());
        acceptances.add(later.getId());
        acceptanceRows.put(later.getId(), later);
        MedicalStatusResponse pirosView = service.getStatus(anna.getId(), pirosAdmin);
        assertThat(pirosView.acceptancePending()).isFalse();
        assertThat(pirosView.rejectionReason()).isNull();
        assertThat(pirosView.rejectedAt()).isNull();
        MedicalCertificate rejectedRow = current;
        when(certificateRepository.findHistoryByProfileId(anna.getId())).thenReturn(List.of(rejectedRow));
        assertThat(service.getStatus(anna.getId(), parent).rejectionReason()).isEqualTo("ILLEGIBLE");
    }

    @Test
    void theStatusTellsAClubWhetherItsEntryGoesThrough() {
        when(compliance.isClubReady(piros)).thenReturn(true);

        // No certificate yet: a club the family has not accepted may enter the first one.
        assertThat(service.getStatus(anna.getId(), pirosCoach).entryAllowed()).isTrue();
        assertThat(service.getStatus(anna.getId(), pirosAdmin).entryAllowed()).isTrue();

        submitByParent();
        when(compliance.isClubReady(piros)).thenReturn(true);
        acceptances.remove(new MedicalClubAcceptanceId(anna.getId(), piros.getId()));

        assertThat(service.getStatus(anna.getId(), pirosCoach).entryAllowed()).isFalse();
        assertThat(service.getStatus(anna.getId(), pirosAdmin).entryAllowed()).isFalse();
        assertThat(service.getStatus(anna.getId(), kekCoach).entryAllowed()).isTrue();
        assertThat(service.getStatus(anna.getId(), parent).entryAllowed()).isNull();
    }

    @Test
    void acceptingAClubLocksTheProfileFirst() {
        submitByParent();
        when(compliance.isClubReady(piros)).thenReturn(true);
        clearInvocations(playerProfileRepository);

        service.acceptClub(anna.getId(), new MedicalClubAcceptanceRequest(piros.getId(), true), parent);

        org.mockito.InOrder order = inOrder(playerProfileRepository, acceptanceRepository);
        order.verify(playerProfileRepository).findByIdForUpdate(anna.getId());
        order.verify(acceptanceRepository).save(any());
    }

    // ---------------------------------------------------------------- helpers

    private void accept(Club club) {
        acceptances.add(new MedicalClubAcceptanceId(anna.getId(), club.getId()));
    }

    private void submitByParent() {
        service.submit(anna.getId(), new SubmitMedicalCertificateRequest("VERSENYEZHET", UNTIL, true, null, null, null), parent);
    }

    private MedicalCertificate keep(MedicalCertificate row) {
        if (row.isCurrent()) {
            current = row;
        } else if (row.isPending()) {
            pending = row;
        }
        return row;
    }

    private void uploadByParent() {
        service.submit(anna.getId(), new SubmitMedicalCertificateRequest("VERSENYEZHET", UNTIL, true, "image/jpeg", 1000L, true), parent);
    }

    private MedicalCertificate row() {
        MedicalCertificate row = new MedicalCertificate();
        row.setId(UUID.randomUUID());
        row.setPlayerProfileId(anna.getId());
        row.setResult(MedicalResult.VERSENYEZHET);
        row.setValidUntil(UNTIL);
        row.setEvidence(MedicalCertificate.Evidence.DATE_ONLY);
        row.setSubmittedByRole(MedicalSubmitterRole.PARENT);
        row.setAcknowledgementVersion(MedicalCertificate.ACKNOWLEDGEMENT_DATE);
        row.setCreatedAt(NOW.minusSeconds(3_600));
        row.setCompletedAt(NOW.minusSeconds(3_600));
        return row;
    }

    private static Club club(String name) {
        Club club = new Club();
        club.setId(UUID.randomUUID());
        club.setName(name);
        club.setMedicalMode(MedicalMode.ON);
        club.setMedicalLegalBasis("2004. évi I. törvény");
        club.setMedicalNoticeUrl("https://example.org/" + name);
        club.setMedicalNoticeVersion(2);
        return club;
    }

    private static Team team(Club club) {
        Team team = new Team();
        team.setId(UUID.randomUUID());
        team.setName(club.getName() + " U12");
        team.setClub(club);
        team.setMedicalMode(MedicalMode.ON);
        return team;
    }

    private TeamRoster roster(Team team) {
        TeamRoster roster = new TeamRoster();
        roster.setId(new TeamRosterId(anna.getId(), team.getId()));
        roster.setTeam(team);
        return roster;
    }

    private static User user(UserRole hat) {
        User user = TestHats.user(hat);
        user.setId(UUID.randomUUID());
        TestHats.grant(user, hat);
        return user;
    }

    private User clubAdmin(Club club) {
        User admin = user(UserRole.CLUB_ADMIN);
        when(userAccessService.hasHat(admin, UserRole.CLUB_ADMIN)).thenReturn(true);
        when(userAccessService.isClubAdmin(admin, club.getId())).thenReturn(true);
        return admin;
    }

    private User coach(Team team) {
        User coach = user(UserRole.COACH);
        when(userAccessService.hasHat(coach, UserRole.COACH)).thenReturn(true);
        when(teamMembershipQuery.isCoachOnTeam(coach.getId(), team.getId())).thenReturn(true);
        return coach;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfAny(BadRequestException.class, ConflictException.class, ForbiddenException.class, NotFoundException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getMessageCode()).isEqualTo(code));
    }
}
