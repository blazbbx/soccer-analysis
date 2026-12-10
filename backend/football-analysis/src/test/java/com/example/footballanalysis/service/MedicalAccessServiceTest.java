package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.User;

import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.MedicalEvidence;
import com.example.footballanalysis.model.db.MedicalMode;
import com.example.footballanalysis.model.db.MedicalSubmitterRole;
import com.example.footballanalysis.model.db.PlayerParentId;
import com.example.footballanalysis.model.db.PlayerProfile;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.repository.PlayerParentRepository;
import com.example.footballanalysis.repository.TeamMembershipQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MedicalAccessServiceTest {

    @Mock
    private UserAccessService userAccessService;
    @Mock
    private PlayerParentRepository playerParentRepository;
    @Mock
    private TeamMembershipQuery teamMembershipQuery;
    @Mock
    private MedicalRequirementService medicalRequirementService;
    @Mock
    private com.example.footballanalysis.repository.PlayerProfileRepository playerProfileRepository;
    @Mock
    private MedicalAgePolicy agePolicy;
    @Mock
    private com.example.footballanalysis.repository.MedicalClubAcceptanceRepository acceptanceRepository;
    @InjectMocks
    private MedicalAccessService medicalAccess;

    private final UUID profileId = UUID.randomUUID();
    private final UUID clubA = UUID.randomUUID();
    private final UUID clubB = UUID.randomUUID();

    @org.junit.jupiter.api.BeforeEach
    void minorsByDefault() {
        PlayerProfile child = new PlayerProfile();
        child.setId(profileId);
        lenient().when(playerProfileRepository.findById(any())).thenReturn(java.util.Optional.of(child));
        lenient().when(agePolicy.isMinor(any())).thenReturn(true);
    }

    @Test
    void aClubAdminOnlyReachesTheChildThroughTheirOwnRequiringClub() {
        User adminOfB = TestHats.user(UserRole.CLUB_ADMIN);
        adminOfB.setId(UUID.randomUUID());
        TestHats.grant(adminOfB, UserRole.CLUB_ADMIN);
        when(userAccessService.hasHat(adminOfB, UserRole.CLUB_ADMIN)).thenReturn(true);
        // The child is required in club A only. Club B is OFF, so it is not among the requiring clubs.
        Team teamA = new Team();
        teamA.setId(UUID.randomUUID());
        teamA.setClub(club(clubA));
        when(medicalRequirementService.requiringTeams(profileId)).thenReturn(List.of(teamA));
        when(medicalRequirementService.readyClubsAmong(List.of(teamA))).thenReturn(List.of(teamA.getClub()));
        lenient().when(userAccessService.isClubAdmin(adminOfB, clubB)).thenReturn(true);
        lenient().when(userAccessService.isClubAdmin(adminOfB, clubA)).thenReturn(false);

        assertThat(medicalAccess.isClubAdminRequiringProfile(adminOfB, profileId)).isFalse();
        assertThat(medicalAccess.managerRole(adminOfB, profileId)).isEmpty();

        when(userAccessService.isClubAdmin(adminOfB, clubA)).thenReturn(true);
        assertThat(medicalAccess.managerRole(adminOfB, profileId)).contains(MedicalSubmitterRole.CLUB_ADMIN);
    }

    @Test
    void aCoachOnlySeesTheDateOnAnOnTeam() {
        User coach = TestHats.user(UserRole.COACH);
        coach.setId(UUID.randomUUID());
        TestHats.grant(coach, UserRole.COACH);
        Team onTeam = MedicalRequirementServiceTest.team(MedicalRequirementServiceTest.club(MedicalMode.ON, 3), MedicalMode.INHERIT);
        when(userAccessService.hasHat(coach, UserRole.COACH)).thenReturn(true);
        when(medicalRequirementService.requiringTeams(profileId)).thenReturn(List.of(onTeam));
        when(medicalRequirementService.readyClubsAmong(List.of(onTeam))).thenReturn(List.of(onTeam.getClub()));
        when(teamMembershipQuery.isCoachOnTeam(coach.getId(), onTeam.getId())).thenReturn(false);

        assertThat(medicalAccess.isCoachRequiringProfile(coach, profileId)).isFalse();

        when(teamMembershipQuery.isCoachOnTeam(coach.getId(), onTeam.getId())).thenReturn(true);
        assertThat(medicalAccess.isCoachRequiringProfile(coach, profileId)).isTrue();

        PlayerProfile profile = new PlayerProfile();
        profile.setId(profileId);
        assertThat(medicalAccess.submitterRole(coach, profile)).contains(MedicalSubmitterRole.COACH);
    }

    @Test
    void theParentComesFirstAndDoesNotDependOnTheClub() {
        User parent = TestHats.user(UserRole.PARENT);
        parent.setId(UUID.randomUUID());
        when(playerParentRepository.existsById(new PlayerParentId(parent.getId(), profileId))).thenReturn(true);

        assertThat(medicalAccess.managerRole(parent, profileId)).contains(MedicalSubmitterRole.PARENT);
    }

    @Test
    void theChildAccountNeedsTheUploadRight() {
        User child = TestHats.user(UserRole.PLAYER);
        child.setId(UUID.randomUUID());
        PlayerProfile profile = new PlayerProfile();
        profile.setId(profileId);
        profile.setLinkedUser(child);
        lenient().when(playerParentRepository.existsById(any())).thenReturn(false);
        lenient().when(userAccessService.hasHat(eq(child), any())).thenReturn(false);

        assertThat(medicalAccess.submitterRole(child, profile)).isEmpty();

        profile.setCanUploadMedical(true);
        assertThat(medicalAccess.submitterRole(child, profile)).contains(MedicalSubmitterRole.PLAYER);
    }

    @Test
    void thePlatformAdminIsNotAManager() {
        User operator = TestHats.user(UserRole.ADMIN);
        operator.setId(UUID.randomUUID());
        TestHats.grant(operator, UserRole.ADMIN);
        PlayerProfile profile = new PlayerProfile();
        profile.setId(profileId);
        lenient().when(userAccessService.isAdmin(operator)).thenReturn(true);
        lenient().when(userAccessService.hasHat(eq(operator), any())).thenReturn(false);
        lenient().when(playerParentRepository.existsById(any())).thenReturn(false);

        assertThat(medicalAccess.managerRole(operator, profileId)).isEmpty();
        assertThat(medicalAccess.submitterRole(operator, profile)).isEmpty();
    }

    @Test
    void aClubAdminOrCoachHatOnThePlatformAdminsAccountOpensNothing() {
        User operator = TestHats.user(UserRole.ADMIN);
        operator.setId(UUID.randomUUID());
        TestHats.grant(operator, UserRole.ADMIN);
        Team onTeam = MedicalRequirementServiceTest.team(MedicalRequirementServiceTest.club(MedicalMode.ON, 3), MedicalMode.INHERIT);
        when(userAccessService.isAdmin(operator)).thenReturn(true);
        lenient().when(userAccessService.hasHat(eq(operator), any())).thenReturn(true);
        lenient().when(userAccessService.isClubAdmin(eq(operator), any())).thenReturn(true);
        lenient().when(medicalRequirementService.requiringTeams(profileId)).thenReturn(List.of(onTeam));
        lenient().when(teamMembershipQuery.isCoachOnTeam(operator.getId(), onTeam.getId())).thenReturn(true);

        assertThat(medicalAccess.isClubAdminRequiringProfile(operator, profileId)).isFalse();
        assertThat(medicalAccess.isClubAdminRequiringFile(operator, profileId)).isFalse();
        assertThat(medicalAccess.isCoachRequiringProfile(operator, profileId)).isFalse();
        assertThat(medicalAccess.isCoachWithFileAccess(operator, profileId)).isFalse();
        assertThat(medicalAccess.managerRole(operator, profileId)).isEmpty();
    }

    @Test
    void thePlatformAdminOfItsOwnChildStaysItsParent() {
        User operator = TestHats.user(UserRole.ADMIN);
        operator.setId(UUID.randomUUID());
        TestHats.grant(operator, UserRole.ADMIN);
        PlayerProfile profile = new PlayerProfile();
        profile.setId(profileId);
        lenient().when(userAccessService.isAdmin(operator)).thenReturn(true);
        when(playerParentRepository.existsById(new PlayerParentId(operator.getId(), profileId))).thenReturn(true);

        assertThat(medicalAccess.managerRole(operator, profileId)).contains(MedicalSubmitterRole.PARENT);
    }

    // ---------------------------------------------------------------- ready clubs

    /** Only a ready club sees the child's certificate (docs/tervek/sportorvosi-egyszerusites.md, D1). */
    @Test
    void theClubAdminAndTheCoachReachTheChildOnlyThroughAReadyClub() {
        Club ready = MedicalRequirementServiceTest.club(MedicalMode.ON, 3);
        ready.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        ready.setMedicalCoachFileAccess(true);
        Club notReady = MedicalRequirementServiceTest.club(MedicalMode.ON, 3);
        notReady.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        notReady.setMedicalCoachFileAccess(true);
        Team readyTeam = MedicalRequirementServiceTest.team(ready, MedicalMode.INHERIT);
        Team notReadyTeam = MedicalRequirementServiceTest.team(notReady, MedicalMode.INHERIT);
        when(medicalRequirementService.requiringTeams(profileId)).thenReturn(List.of(readyTeam, notReadyTeam));
        when(medicalRequirementService.readyClubsAmong(any())).thenReturn(List.of(ready));
        lenient().when(medicalRequirementService.readyRequiringClubs(profileId)).thenReturn(List.of(ready));
        // The family accepted both clubs: only readiness decides here.
        lenient().when(acceptanceRepository.findClubIdsByProfileId(profileId)).thenReturn(Set.of(ready.getId(), notReady.getId()));

        User notReadyAdmin = clubAdmin(notReady);
        User notReadyCoach = coach(notReadyTeam);
        assertThat(medicalAccess.isClubAdminRequiringProfile(notReadyAdmin, profileId)).isFalse();
        assertThat(medicalAccess.isClubAdminRequiringFile(notReadyAdmin, profileId)).isFalse();
        assertThat(medicalAccess.isCoachRequiringProfile(notReadyCoach, profileId)).isFalse();
        assertThat(medicalAccess.isCoachWithFileAccess(notReadyCoach, profileId)).isFalse();
        assertThat(medicalAccess.actorClubsFor(notReadyAdmin, profileId)).isEmpty();
        assertThat(medicalAccess.actorClubsFor(notReadyCoach, profileId)).isEmpty();

        User readyAdmin = clubAdmin(ready);
        User readyCoach = coach(readyTeam);
        assertThat(medicalAccess.isClubAdminRequiringProfile(readyAdmin, profileId)).isTrue();
        assertThat(medicalAccess.isClubAdminRequiringFile(readyAdmin, profileId)).isTrue();
        assertThat(medicalAccess.isCoachRequiringProfile(readyCoach, profileId)).isTrue();
        assertThat(medicalAccess.isCoachWithFileAccess(readyCoach, profileId)).isTrue();
        assertThat(medicalAccess.actorClubsFor(readyAdmin, profileId)).containsExactly(ready.getId());
        assertThat(medicalAccess.actorClubsFor(readyCoach, profileId)).containsExactly(ready.getId());
        assertThat(medicalAccess.acceptedActorClubsFor(readyAdmin, profileId)).containsExactly(ready.getId());
        // Not accepted: the club does not count among those the caller verifies through.
        when(acceptanceRepository.findClubIdsByProfileId(profileId)).thenReturn(Set.of(notReady.getId()));
        assertThat(medicalAccess.acceptedActorClubsFor(readyAdmin, profileId)).isEmpty();
        assertThat(medicalAccess.acceptedActorClubsFor(readyCoach, profileId)).isEmpty();
        when(acceptanceRepository.findClubIdsByProfileId(profileId)).thenReturn(Set.of(ready.getId(), notReady.getId()));

        // The coach opens the file only where its club lets it.
        ready.setMedicalCoachFileAccess(false);
        assertThat(medicalAccess.isCoachWithFileAccess(readyCoach, profileId)).isFalse();
    }

    /** A ready club reaches the child (it may enter), but sees the certificate only after the family accepted it. */
    @Test
    void aReadyClubSeesTheCertificateOnlyAfterTheFamilyAcceptedIt() {
        Club club = MedicalRequirementServiceTest.club(MedicalMode.ON, 3);
        club.setMedicalEvidence(MedicalEvidence.REDACTED_FILE);
        Team team = MedicalRequirementServiceTest.team(club, MedicalMode.INHERIT);
        when(medicalRequirementService.requiringTeams(profileId)).thenReturn(List.of(team));
        when(medicalRequirementService.readyClubsAmong(any())).thenReturn(List.of(club));
        when(acceptanceRepository.findClubIdsByProfileId(profileId)).thenReturn(Set.of());
        User admin = clubAdmin(club);
        User coach = coach(team);

        assertThat(medicalAccess.isClubAdminRequiringProfile(admin, profileId)).isTrue();
        assertThat(medicalAccess.isCoachRequiringProfile(coach, profileId)).isTrue();
        assertThat(medicalAccess.isClubAdminSeeing(admin, profileId)).isFalse();
        assertThat(medicalAccess.isClubAdminRequiringFile(admin, profileId)).isFalse();
        assertThat(medicalAccess.isCoachSeeing(coach, profileId)).isFalse();

        when(acceptanceRepository.findClubIdsByProfileId(profileId)).thenReturn(Set.of(club.getId()));
        assertThat(medicalAccess.isClubAdminSeeing(admin, profileId)).isTrue();
        assertThat(medicalAccess.isClubAdminRequiringFile(admin, profileId)).isTrue();
        assertThat(medicalAccess.isCoachSeeing(coach, profileId)).isTrue();
    }

    private User clubAdmin(Club club) {
        User admin = TestHats.user(UserRole.CLUB_ADMIN);
        admin.setId(UUID.randomUUID());
        lenient().when(userAccessService.hasHat(admin, UserRole.CLUB_ADMIN)).thenReturn(true);
        lenient().when(userAccessService.isClubAdmin(admin, club.getId())).thenReturn(true);
        return admin;
    }

    private User coach(Team team) {
        User coach = TestHats.user(UserRole.COACH);
        coach.setId(UUID.randomUUID());
        lenient().when(userAccessService.hasHat(coach, UserRole.COACH)).thenReturn(true);
        lenient().when(teamMembershipQuery.isCoachOnTeam(coach.getId(), team.getId())).thenReturn(true);
        return coach;
    }

    private static Club club(UUID id) {
        Club club = new Club();
        club.setId(id);
        return club;
    }
}
