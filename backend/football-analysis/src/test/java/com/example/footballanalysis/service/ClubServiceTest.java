package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.User;

import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.model.responses.UserResponse;
import com.example.footballanalysis.model.requests.CreateClubRequest;
import com.example.footballanalysis.model.requests.CreateTeamRequest;
import com.example.footballanalysis.model.requests.UpdateClubRequest;
import com.example.footballanalysis.model.responses.ClubResponse;
import com.example.footballanalysis.model.responses.TeamResponse;
import com.example.footballanalysis.repository.ClubRepository;
import com.example.footballanalysis.repository.TeamRepository;
import com.example.footballanalysis.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ClubService tests")
class ClubServiceTest {

    @Mock
    private ClubRepository clubRepository;
    @Mock
    private TeamRepository teamRepository;
    @Mock
    private TeamService teamService;
    @Mock
    private UserAccessService userAccessService;
    @Mock
    private AuditEventService auditEventService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private com.example.footballanalysis.repository.ClubAdminMembershipRepository clubAdminMembershipRepository;
    @Mock
    private PlatformAdminDirectory platformAdminDirectory;

    private ClubService service() {
        return new ClubService(
                clubRepository, teamRepository, teamService, userAccessService, auditEventService, userRepository,
                clubAdminMembershipRepository, platformAdminDirectory);
    }

    @Test
    void createClub_persistsAndAudits() {
        UUID adminId = UUID.randomUUID();
        Jwt jwt = jwt(adminId);
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(adminId);
        TestHats.grant(admin, UserRole.ADMIN);
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(userAccessService.isAdmin(admin)).thenReturn(true);
        when(clubRepository.save(any(Club.class))).thenAnswer(invocation -> {
            Club saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            saved.setCreatedAt(Instant.now());
            return saved;
        });

        ClubResponse response = service().createClub(
                new CreateClubRequest("Vasas", "VAS", null), jwt);

        assertThat(response.name()).isEqualTo("Vasas");
        assertThat(response.shortName()).isEqualTo("VAS");
        verify(auditEventService).record(
                org.mockito.ArgumentMatchers.eq("CLUB_CREATED"),
                org.mockito.ArgumentMatchers.eq(adminId),
                org.mockito.ArgumentMatchers.eq("CLUB"),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq("name=Vasas"));
    }

    @Test
    void createTeamInClub_doesNotBindActorAsCoach() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        CreateTeamRequest request = new CreateTeamRequest("U13", "U13", null);
        TeamResponse created = new TeamResponse(
                UUID.randomUUID(), "U13", "U13", null, clubId, "Vasas", List.of(), List.of(), List.of(), List.of());
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(teamService.createTeam(any(CreateTeamRequest.class), eq(admin))).thenReturn(created);

        TeamResponse response = service().createTeamInClub(clubId, request, jwt);

        assertThat(response.name()).isEqualTo("U13");
        verify(teamService).createTeam(new CreateTeamRequest("U13", "U13", null, clubId), admin);
    }

    @Test
    void getClub_notFound() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.findById(clubId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().getClub(clubId, jwt))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void listClubTeams_forbiddenWhenNoAccess() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User coach = TestHats.user(UserRole.COACH);
        coach.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(coach, UserRole.COACH);
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(coach);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(userAccessService.hasClubAccess(coach, clubId)).thenReturn(false);

        assertThatThrownBy(() -> service().listClubTeams(clubId, jwt))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void listClubs_adminSeesAll() {
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        Club club = new Club();
        club.setId(UUID.randomUUID());
        club.setName("Fradi");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(userAccessService.isAdmin(admin)).thenReturn(true);
        when(userAccessService.clubIdsAdministeredBy(admin)).thenReturn(Set.of());
        when(clubRepository.findPageOrderedByName(any())).thenReturn(new PageImpl<>(List.of(club)));

        assertThat(service().listClubs(jwt, null, null, null).items()).extracting(ClubResponse::name).containsExactly("Fradi");
    }

    @Test
    void listClubs_inTheClubAdminViewOnlyTheAdministeredClubs() {
        Jwt jwt = jwt(UUID.randomUUID());
        User coachAndAdmin = TestHats.user(UserRole.COACH, UserRole.CLUB_ADMIN);
        coachAndAdmin.setId(UUID.fromString(jwt.getSubject()));
        Club administered = new Club();
        administered.setId(UUID.randomUUID());
        administered.setName("team");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(coachAndAdmin);
        when(clubRepository.findPageAdministeredBy(eq(coachAndAdmin.getId()), any())).thenReturn(new PageImpl<>(List.of(administered)));

        var page = service().listClubs(jwt, null, null, UserRole.CLUB_ADMIN);

        assertThat(page.items()).extracting(ClubResponse::name).containsExactly("team");
        assertThat(page.total()).isEqualTo(1L);
        verify(clubRepository, never()).findPageForMember(any(), any(), any());
    }

    @Test
    void listClubUsers_queryFindsANameThatIsOnlyOnTheSecondUnfilteredPage() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        User alma = fan("Alma", "Anna");
        User beke = fan("Beke", "Bela");
        User ceres = fan("Ceres", "Cili");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(userRepository.findAllClubMemberPage(clubId, 2, 0))
                .thenReturn(List.of(row(alma.getId(), 3), row(beke.getId(), 3)));
        when(userRepository.findAllClubMemberPage(clubId, 2, 2)).thenReturn(List.of(row(ceres.getId(), 3)));
        when(userRepository.findAllById(List.of(alma.getId(), beke.getId()))).thenReturn(List.of(alma, beke));
        when(userRepository.findAllById(List.of(ceres.getId()))).thenReturn(List.of(ceres));
        when(userRepository.findClubMemberPage(clubId, "%ceres cili%", 2, 0)).thenReturn(List.of(row(ceres.getId(), 1)));

        var first = service().listClubUsers(clubId, null, 1, 2, jwt);
        var second = service().listClubUsers(clubId, "  ", 2, 2, jwt);
        var found = service().listClubUsers(clubId, "  Ceres   Cili  ", 1, 2, jwt);

        assertThat(first.items()).extracting(UserResponse::lastName).containsExactly("Alma", "Beke");
        assertThat(first.total()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(second.items()).extracting(UserResponse::lastName).containsExactly("Ceres");
        assertThat(found.items()).extracting(UserResponse::lastName).containsExactly("Ceres");
        assertThat(found.items().get(0).teams()).isNull();
        assertThat(found.total()).isEqualTo(1);
        assertThat(found.page()).isEqualTo(1);
        verify(userRepository, never()).countUsersInClub(any(), any());
        verify(userRepository, never()).countAllUsersInClub(any());
        // Without a search the "%" pattern query must not run: its generic plan reads the whole users table.
        verify(userRepository, never()).findClubMemberPage(any(), eq("%"), anyInt(), anyInt());
    }

    @Test
    void listClubUsers_labelsComeFromClubAdminsAndKeycloakNotFromThePrimaryRole() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        // Primary role COACH, but admin of this club.
        User thisClubAdmin = fan("Alma", "Anna");
        TestHats.grant(thisClubAdmin, UserRole.COACH);
        // Primary role CLUB_ADMIN of another club: a plain member here.
        User otherClubAdmin = fan("Beke", "Bela");
        TestHats.grant(otherClubAdmin, UserRole.CLUB_ADMIN);
        // Primary role FAN in the database, platform admin in Keycloak.
        User keycloakAdmin = fan("Ceres", "Cili");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(userRepository.findAllClubMemberPage(clubId, 20, 0)).thenReturn(List.of(
                row(thisClubAdmin.getId(), 3), row(otherClubAdmin.getId(), 3), row(keycloakAdmin.getId(), 3)));
        when(userRepository.findAllById(List.of(thisClubAdmin.getId(), otherClubAdmin.getId(), keycloakAdmin.getId())))
                .thenReturn(List.of(thisClubAdmin, otherClubAdmin, keycloakAdmin));
        com.example.footballanalysis.model.db.ClubAdminMembership membership =
                new com.example.footballanalysis.model.db.ClubAdminMembership();
        membership.setId(new com.example.footballanalysis.model.db.ClubAdminMembershipId(thisClubAdmin.getId(), clubId));
        when(clubAdminMembershipRepository.findByClub_Id(clubId)).thenReturn(List.of(membership));
        when(platformAdminDirectory.adminIdsForDisplay()).thenReturn(Set.of(keycloakAdmin.getId()));

        var page = service().listClubUsers(clubId, null, 1, 20, jwt);

        assertThat(page.items()).extracting(UserResponse::clubAdmin).containsExactly(true, false, false);
        assertThat(page.items()).extracting(UserResponse::platformAdmin).containsExactly(false, false, true);
    }

    @Test
    void listClubUsers_pastTheLastPageCountsSeparatelySoTheClientCanStepBack() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(userRepository.findAllClubMemberPage(clubId, 2, 4)).thenReturn(List.of());
        when(userRepository.countAllUsersInClub(clubId)).thenReturn(3L);

        var page = service().listClubUsers(clubId, null, 3, 2, jwt);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void listClubUsers_emptyFirstPageNeedsNoSeparateCount() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.existsById(clubId)).thenReturn(true);
        when(userRepository.findClubMemberPage(clubId, "%nobody%", 20, 0)).thenReturn(List.of());

        var page = service().listClubUsers(clubId, "nobody", 1, 20, jwt);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        verify(userRepository, never()).countUsersInClub(any(), any());
        verify(userRepository, never()).countAllUsersInClub(any());
    }

    private static UserRepository.ClubMemberRow row(UUID id, long total) {
        return new UserRepository.ClubMemberRow() {
            @Override
            public UUID getId() {
                return id;
            }

            @Override
            public Long getTotal() {
                return total;
            }
        };
    }

    @Test
    void updateClub_changesName() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        Club club = new Club();
        club.setId(clubId);
        club.setName("Old");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.findById(clubId)).thenReturn(Optional.of(club));
        when(clubRepository.save(club)).thenReturn(club);

        ClubResponse response = service().updateClub(
                clubId, new UpdateClubRequest("New", "N", null), jwt);

        assertThat(response.name()).isEqualTo("New");
        verify(auditEventService).record(
                org.mockito.ArgumentMatchers.eq("CLUB_UPDATED"),
                org.mockito.ArgumentMatchers.eq(admin.getId()),
                org.mockito.ArgumentMatchers.eq("CLUB"),
                org.mockito.ArgumentMatchers.eq(clubId.toString()),
                org.mockito.ArgumentMatchers.eq("name=New"));
    }

    @Test
    void deleteClub_removesEmptyClub() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        Club club = new Club();
        club.setId(clubId);
        club.setName("Gone");
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.findById(clubId)).thenReturn(Optional.of(club));
        when(teamRepository.findByClub_Id(clubId)).thenReturn(List.of());

        service().deleteClub(clubId, jwt);

        verify(clubRepository).delete(club);
        verify(auditEventService).record(
                org.mockito.ArgumentMatchers.eq("CLUB_DELETED"),
                org.mockito.ArgumentMatchers.eq(admin.getId()),
                org.mockito.ArgumentMatchers.eq("CLUB"),
                org.mockito.ArgumentMatchers.eq(clubId.toString()),
                org.mockito.ArgumentMatchers.eq("name=Gone"));
    }

    @Test
    void deleteClub_rejectsWhenTeamsRemain() {
        UUID clubId = UUID.randomUUID();
        Jwt jwt = jwt(UUID.randomUUID());
        User admin = TestHats.user(UserRole.ADMIN);
        admin.setId(UUID.fromString(jwt.getSubject()));
        TestHats.grant(admin, UserRole.ADMIN);
        Club club = new Club();
        club.setId(clubId);
        club.setName("Busy");
        Team team = new Team();
        team.setId(UUID.randomUUID());
        when(userAccessService.resolveCurrentUser(jwt)).thenReturn(admin);
        when(clubRepository.findById(clubId)).thenReturn(Optional.of(club));
        when(teamRepository.findByClub_Id(clubId)).thenReturn(List.of(team));

        assertThatThrownBy(() -> service().deleteClub(clubId, jwt))
                .isInstanceOf(ConflictException.class);
        verify(clubRepository, org.mockito.Mockito.never()).delete(club);
    }

    private static User fan(String lastName, String firstName) {
        User fan = TestHats.user(UserRole.FAN);
        fan.setId(UUID.randomUUID());
        fan.setLastName(lastName);
        fan.setFirstName(firstName);
        fan.setEmail(lastName.toLowerCase() + "@example.com");
        TestHats.grant(fan, UserRole.FAN);
        return fan;
    }

    private Jwt jwt(UUID subject) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(subject.toString())
                .claim("email", "user@test.com")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }
}
