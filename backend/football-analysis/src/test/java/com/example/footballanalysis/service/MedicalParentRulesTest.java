package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.User;

import com.example.footballanalysis.exception.AppException;
import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.MedicalCertificate;
import com.example.footballanalysis.model.db.MedicalResult;
import com.example.footballanalysis.model.db.MedicalSubmitterRole;
import com.example.footballanalysis.model.db.PlayerParentId;
import com.example.footballanalysis.model.db.PlayerProfile;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.model.requests.SetMedicalUploadRightRequest;
import com.example.footballanalysis.model.requests.SubmitMedicalCertificateRequest;
import com.example.footballanalysis.repository.AuditEventRepository;
import com.example.footballanalysis.repository.MedicalCertificateRepository;
import com.example.footballanalysis.repository.MedicalClubAcceptanceRepository;
import com.example.footballanalysis.repository.PlayerParentRepository;
import com.example.footballanalysis.repository.PlayerProfileRepository;
import com.example.footballanalysis.repository.TeamMembershipQuery;
import com.example.footballanalysis.repository.TeamRepository;
import com.example.footballanalysis.repository.TeamRosterRepository;
import com.example.footballanalysis.repository.UserRepository;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The age rules (docs/sportorvosi-jogszeruseg.md, PR 12), with the real
 * {@link MedicalAccessService} and {@link MedicalAgePolicy} on a fixed Budapest clock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MedicalParentRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-29T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 29);

    @Mock private MedicalCertificateRepository certificateRepository;
    @Mock private MedicalClubAcceptanceRepository acceptanceRepository;
    @Mock private PlayerProfileRepository playerProfileRepository;
    @Mock private PlayerParentRepository playerParentRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamRosterRepository teamRosterRepository;
    @Mock private TeamMembershipQuery teamMembershipQuery;
    @Mock private UserRepository userRepository;
    @Mock private UserAccessService userAccessService;
    @Mock private MedicalRequirementService medicalRequirement;
    @Mock private MedicalFileStore fileStore;
    @Mock private MedicalStorageGuard storageGuard;
    @Mock private MedicalCompliance compliance;
    @Mock private AuditEventService auditEventService;
    @Mock private AuditEventRepository auditEventRepository;
    @Mock private PlatformTransactionManager transactionManager;

    private MedicalCertificateService service;
    private PlayerProfile profile;
    private User parent;
    private User otherParent;
    private User player;
    private User clubAdmin;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneId.of("Europe/Budapest"));
        MedicalAccessService access = new MedicalAccessService(userAccessService, playerParentRepository, teamMembershipQuery,
                medicalRequirement, playerProfileRepository, new MedicalAgePolicy(clock), acceptanceRepository);
        service = new MedicalCertificateService(certificateRepository, playerProfileRepository, teamRepository,
                teamRosterRepository, teamMembershipQuery, userRepository, userAccessService, access, medicalRequirement, fileStore,
                storageGuard, compliance, auditEventService, auditEventRepository, acceptanceRepository, clock, transactionManager);
        profile = new PlayerProfile();
        profile.setId(UUID.randomUUID());
        parent = parent();
        otherParent = parent();
        player = TestHats.user(UserRole.PLAYER);
        player.setId(UUID.randomUUID());
        TestHats.grant(player, UserRole.PLAYER);
        profile.setLinkedUser(player);
        clubAdmin = TestHats.user(UserRole.CLUB_ADMIN);
        clubAdmin.setId(UUID.randomUUID());
        TestHats.grant(clubAdmin, UserRole.CLUB_ADMIN);
        when(playerProfileRepository.findById(profile.getId())).thenReturn(Optional.of(profile));
        when(playerProfileRepository.findByIdForUpdate(profile.getId())).thenReturn(Optional.of(profile));
        when(playerProfileRepository.findByLinkedUser_Id(player.getId())).thenReturn(Optional.of(profile));
        when(playerParentRepository.existsById(new PlayerParentId(parent.getId(), profile.getId()))).thenReturn(true);
        when(playerParentRepository.existsById(new PlayerParentId(otherParent.getId(), profile.getId()))).thenReturn(true);
        when(userAccessService.hasHat(clubAdmin, UserRole.CLUB_ADMIN)).thenReturn(true);
        UUID clubId = UUID.randomUUID();
        Club club = MedicalClubBindingStubs.readyClub(clubId, "Kék FC");
        Team team = new Team();
        team.setId(UUID.randomUUID());
        team.setClub(club);
        when(medicalRequirement.requiringTeams(profile.getId())).thenReturn(List.of(team));
        when(acceptanceRepository.findClubIdsByProfileId(profile.getId())).thenReturn(Set.of(clubId));
        when(userAccessService.isClubAdmin(clubAdmin, clubId)).thenReturn(true);
        when(medicalRequirement.isRequired(profile.getId())).thenReturn(true);
        when(medicalRequirement.requiredProfileIds(anyCollection())).thenReturn(Set.of(profile.getId()));
        when(certificateRepository.findHistoryByProfileId(profile.getId())).thenReturn(List.of());
        when(certificateRepository.findCurrentByProfileId(profile.getId())).thenReturn(Optional.empty());
        when(certificateRepository.findPendingByProfileId(profile.getId())).thenReturn(List.of());
        when(compliance.isClubReady(any())).thenReturn(true);
        when(fileStore.uploadUrl(anyString(), anyString(), anyLong())).thenReturn("http://minio/put");
        MedicalClubBindingStubs.wire(medicalRequirement, null, profile.getId(), club);
    }

    // ---------------------------------------------------------------- upload right

    @Test
    void underEighteenOnlyTheParentSetsTheUploadRightEvenWithAnEmptyDateOfBirth() {
        for (LocalDate birth : new LocalDate[]{TODAY.minusYears(17), null}) {
            profile.setDateOfBirth(birth);
            assertCode(() -> service.setUploadRight(profile.getId(), new SetMedicalUploadRightRequest(true), clubAdmin),
                    "error.medical.upload_right_parent_only");
            User operator = TestHats.user(UserRole.ADMIN);
            operator.setId(UUID.randomUUID());
            TestHats.grant(operator, UserRole.ADMIN);
            assertCode(() -> service.setUploadRight(profile.getId(), new SetMedicalUploadRightRequest(true), operator),
                    "error.auth.forbidden");
            assertThat(profile.isCanUploadMedical()).isFalse();

            service.setUploadRight(profile.getId(), new SetMedicalUploadRightRequest(true), parent);
            assertThat(profile.isCanUploadMedical()).isTrue();
            profile.setCanUploadMedical(false);
        }
    }

    @Test
    void fromEighteenTheUploadRightIsNotSetAtAll() {
        profile.setDateOfBirth(TODAY.minusYears(18));

        assertCode(() -> service.setUploadRight(profile.getId(), new SetMedicalUploadRightRequest(true), parent),
                "error.medical.upload_right_adult");
    }

    // ---------------------------------------------------------------- the adult player

    @Test
    void theAdultPlayerSubmitsOpensAndWithdrawsWithoutTheUploadRight() {
        profile.setDateOfBirth(TODAY.minusYears(19));
        var upload = service.submit(profile.getId(), new SubmitMedicalCertificateRequest("VERSENYEZHET", LocalDate.of(2027, 5, 3),
                true, null, null, null), player);
        assertThat(upload.completed()).isTrue();
        ArgumentCaptor<MedicalCertificate> saved = ArgumentCaptor.forClass(MedicalCertificate.class);
        verify(certificateRepository).save(saved.capture());
        assertThat(saved.getValue().getSubmittedByRole()).isEqualTo(MedicalSubmitterRole.PLAYER);

        MedicalCertificate current = fileRow();
        when(medicalRequirement.fileRequired(profile.getId())).thenReturn(true);
        service.openFile(profile.getId(), current.getId(), player);
        service.withdraw(profile.getId(), current.getId(), player);
        assertThat(current.getWithdrawnAt()).isEqualTo(NOW);
    }

    @Test
    void aMinorPlayerWithoutTheRightCannotWithdrawOrOpen() {
        profile.setDateOfBirth(TODAY.minusYears(17).plusDays(1));
        MedicalCertificate current = fileRow();

        assertCode(() -> service.withdraw(profile.getId(), current.getId(), player), "error.auth.forbidden");
        assertCode(() -> service.openFile(profile.getId(), current.getId(), player), "error.auth.forbidden");
    }

    @Test
    void theParentOfAnAdultSeesNothingUntilThePlayerAllowsIt() {
        profile.setDateOfBirth(TODAY.minusYears(18));
        fileRow();

        assertThatThrownBy(() -> service.getStatus(profile.getId(), parent)).isInstanceOf(ForbiddenException.class);
        var children = service.childSummaries(List.of(profile));
        assertThat(children.get(profile.getId()).adultManaged()).isTrue();
        assertThat(children.get(profile.getId()).required()).isFalse();
        assertThat(children.get(profile.getId()).status()).isNull();

        var answer = service.setParentAccess(new SetMedicalUploadRightRequest(true), player);
        assertThat(answer.allowed()).isTrue();
        verify(auditEventService).record(eq("MEDICAL_PARENT_ACCESS_SET"), eq(player.getId()), eq("PLAYER_PROFILE"), any(), any());
        assertThat(service.getStatus(profile.getId(), parent).required()).isTrue();
        assertThat(service.childSummaries(List.of(profile)).get(profile.getId()).adultManaged()).isFalse();
    }

    @Test
    void theAccessChangesTheDayOfTheEighteenthBirthday() {
        profile.setDateOfBirth(LocalDate.of(2008, 10, 30));
        fileRow();
        assertThat(service.getStatus(profile.getId(), parent).required()).isTrue();

        profile.setDateOfBirth(LocalDate.of(2008, 10, 29));
        assertThatThrownBy(() -> service.getStatus(profile.getId(), parent)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void aMinorCannotSetTheParentAccess() {
        profile.setDateOfBirth(TODAY.minusYears(16));

        assertCode(() -> service.setParentAccess(new SetMedicalUploadRightRequest(true), player), "error.medical.parent_access_minor");
    }

    @Test
    void theAdultPlayerSeesItsOwnFlags() {
        profile.setDateOfBirth(TODAY.minusYears(20));
        fileRow();

        var mine = service.getMyStatus(player);

        assertThat(mine.adult()).isTrue();
        assertThat(mine.parentAccessAllowed()).isFalse();
        assertThat(mine.certificateId()).isNotNull();
        assertThat(mine.seenBy()).extracting(item -> item.clubName()).containsExactly("Kék FC");
        assertThatThrownBy(() -> service.getStatus(profile.getId(), parent)).isInstanceOf(ForbiddenException.class);
    }

    // ---------------------------------------------------------------- helpers

    private MedicalCertificate fileRow() {
        MedicalCertificate row = new MedicalCertificate();
        row.setId(UUID.randomUUID());
        row.setPlayerProfileId(profile.getId());
        row.setResult(MedicalResult.VERSENYEZHET);
        row.setValidUntil(LocalDate.of(2027, 5, 3));
        row.setEvidence(MedicalCertificate.Evidence.FILE);
        row.setObjectKey("medical/" + profile.getId() + "/" + row.getId());
        row.setContentType("application/pdf");
        row.setSizeBytes(1000L);
        row.setSubmittedByRole(MedicalSubmitterRole.PARENT);
        row.setCreatedAt(NOW.minusSeconds(86_400));
        row.setCompletedAt(NOW.minusSeconds(86_000));
        when(certificateRepository.findCurrentByProfileId(profile.getId())).thenReturn(Optional.of(row));
        when(certificateRepository.findById(row.getId())).thenReturn(Optional.of(row));
        when(certificateRepository.findCurrentByProfileIdIn(anyCollection())).thenReturn(List.of(row));
        return row;
    }

    private static User parent() {
        User parent = TestHats.user(UserRole.PARENT);
        parent.setId(UUID.randomUUID());
        TestHats.grant(parent, UserRole.PARENT);
        return parent;
    }

    private static void assertCode(ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfAny(BadRequestException.class, ConflictException.class, ForbiddenException.class, NotFoundException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getMessageCode()).isEqualTo(code));
    }
}
