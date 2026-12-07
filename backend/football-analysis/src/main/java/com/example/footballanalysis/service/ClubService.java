package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.ForbiddenException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.requests.CreateClubRequest;
import com.example.footballanalysis.model.requests.CreateTeamRequest;
import com.example.footballanalysis.model.requests.UpdateClubRequest;
import com.example.footballanalysis.model.responses.ClubResponse;
import com.example.footballanalysis.model.responses.PageResponse;
import com.example.footballanalysis.model.responses.TeamResponse;
import com.example.footballanalysis.model.responses.UserResponse;
import com.example.footballanalysis.paging.PageQuery;
import com.example.footballanalysis.repository.ClubAdminMembershipRepository;
import com.example.footballanalysis.repository.ClubRepository;
import com.example.footballanalysis.repository.TeamRepository;
import com.example.footballanalysis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ClubService {

    private final ClubRepository clubRepository;
    private final TeamRepository teamRepository;
    private final TeamService teamService;
    private final UserAccessService userAccessService;
    private final AuditEventService auditEventService;
    private final UserRepository userRepository;
    private final ClubAdminMembershipRepository clubAdminMembershipRepository;
    private final PlatformAdminDirectory platformAdminDirectory;

    /**
     * The clubs the caller may open. {@code view} is the caller's active view: in the club admin view
     * ({@code CLUB_ADMIN}) only the clubs it administers, not those where it is only a coach, parent or player.
     */
    @Transactional(readOnly = true)
    public PageResponse<ClubResponse> listClubs(Jwt jwt, Integer page, Integer size, UserRole view) {
        int resolvedPage = PageQuery.page(page);
        int resolvedSize = PageQuery.size(size);
        User actor = userAccessService.resolveCurrentUser(jwt);
        if (view == UserRole.CLUB_ADMIN) {
            if (actor == null || actor.getId() == null) {
                return PageQuery.envelope(List.of(), resolvedPage, resolvedSize, 0);
            }
            Page<Club> result = clubRepository.findPageAdministeredBy(actor.getId(), PageQuery.of(resolvedPage, resolvedSize));
            List<Club> clubs = result == null ? List.of() : result.getContent();
            long total = result == null ? 0 : result.getTotalElements();
            return PageQuery.envelope(clubs.stream().map(club -> toResponse(club, true)).toList(),
                    resolvedPage, resolvedSize, total);
        }
        if (userAccessService.isAdmin(actor)) {
            Set<UUID> administered = userAccessService.clubIdsAdministeredBy(actor);
            Page<Club> result = clubRepository.findPageOrderedByName(PageQuery.of(resolvedPage, resolvedSize));
            List<Club> clubs = result == null ? List.of() : result.getContent();
            long total = result == null ? 0 : result.getTotalElements();
            return PageQuery.envelope(
                    clubs.stream().map(club -> toResponse(club, administered.contains(club.getId()))).toList(),
                    resolvedPage,
                    resolvedSize,
                    total);
        }
        if (actor.getId() == null) {
            return PageQuery.envelope(List.of(), resolvedPage, resolvedSize, 0);
        }
        Set<UUID> administered = userAccessService.clubIdsAdministeredBy(actor);
        Set<UUID> teamIds = userAccessService.getAccessibleTeamIds(actor);
        Page<Club> result = teamIds.isEmpty()
                ? clubRepository.findPageAdministeredBy(actor.getId(), PageQuery.of(resolvedPage, resolvedSize))
                : clubRepository.findPageForMember(actor.getId(), teamIds, PageQuery.of(resolvedPage, resolvedSize));
        List<Club> clubs = result == null ? List.of() : result.getContent();
        long total = result == null ? 0 : result.getTotalElements();
        return PageQuery.envelope(
                clubs.stream().map(club -> toResponse(club, administered.contains(club.getId()))).toList(),
                resolvedPage,
                resolvedSize,
                total);
    }

    @Transactional(readOnly = true)
    public ClubResponse getClub(UUID id, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        Club club = clubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        "error.club.not_found", new Object[]{id}, "Club not found: " + id));
        userAccessService.requireClubAccess(actor, id);
        return toResponse(club, actor);
    }

    @Transactional(readOnly = true)
    public List<TeamResponse> listClubTeams(UUID clubId, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        if (!clubRepository.existsById(clubId)) {
            throw new NotFoundException(
                    "error.club.not_found", new Object[]{clubId}, "Club not found: " + clubId);
        }
        if (userAccessService.isAdmin(actor) || userAccessService.isClubAdmin(actor, clubId)) {
            return teamService.describeTeams(teamRepository.findByClub_Id(clubId));
        }
        if (!userAccessService.hasClubAccess(actor, clubId)) {
            throw new ForbiddenException("error.auth.forbidden", new Object[0], "Access denied to club.");
        }
        Set<UUID> allowed = userAccessService.getAccessibleTeamIds(actor);
        List<Team> visible = teamRepository.findByClub_Id(clubId).stream()
                .filter(team -> allowed.contains(team.getId()))
                .toList();
        return teamService.visibleResponses(visible, actor);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> listClubUsers(UUID clubId, String query, Integer page, Integer size, Jwt jwt) {
        int resolvedPage = PageQuery.page(page);
        int resolvedSize = PageQuery.size(size);
        User actor = userAccessService.resolveCurrentUser(jwt);
        if (!clubRepository.existsById(clubId)) {
            throw new NotFoundException(
                    "error.club.not_found", new Object[]{clubId}, "Club not found: " + clubId);
        }
        userAccessService.requireClubAdmin(actor, clubId);
        // A több szóköz egyre szűkül, hogy a „Kovács  Péter” is illeszkedjen a teljes névre.
        String needle = query == null ? "" : query.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        int offset = (resolvedPage - 1) * resolvedSize;
        // Keresés nélkül a névfeltétel nélküli lekérdezés fut, nem „%” mintával a keresős: annak az általános
        // terve a teljes users táblát olvasná (lásd UserRepository.findAllClubMemberPage).
        String pattern = needle.isEmpty() ? null : "%" + escapeLike(needle) + "%";
        List<UserRepository.ClubMemberRow> rows = pattern == null
                ? userRepository.findAllClubMemberPage(clubId, resolvedSize, offset)
                : userRepository.findClubMemberPage(clubId, pattern, resolvedSize, offset);
        if (rows.isEmpty()) {
            // Az üres lapon nincs sor, amiből a darabszám jönne. Az 1. lapnál ez 0 találat,
            // későbbi lapnál túllapozás, ott külön számolunk, hogy a kliens visszaléphessen.
            long total = resolvedPage == 1 ? 0
                    : pattern == null ? userRepository.countAllUsersInClub(clubId)
                    : userRepository.countUsersInClub(clubId, pattern);
            return PageQuery.envelope(List.of(), resolvedPage, resolvedSize, total);
        }
        long total = rows.get(0).getTotal();
        List<UUID> ids = rows.stream().map(UserRepository.ClubMemberRow::getId).toList();
        Map<UUID, User> byId = userRepository.findAllById(ids).stream()
                .collect(java.util.stream.Collectors.toMap(User::getId, user -> user));
        // The labels come from the real sources, not the primary role: Keycloak for the platform admin,
        // club_admins for this club (an admin of another club is a plain member here).
        Set<UUID> clubAdminIds = clubAdminMembershipRepository.findByClub_Id(clubId).stream()
                .map(membership -> membership.getId().getUserId())
                .collect(java.util.stream.Collectors.toSet());
        Set<UUID> platformAdminIds = platformAdminDirectory.adminIdsForDisplay();
        List<UserResponse> items = ids.stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .map(user -> new UserResponse(
                        user.getId(),
                        user.getEmail(),
                        user.getFirstName(),
                        user.getLastName(),
                        user.getCreatedAt(),
                        null,
                        platformAdminIds.contains(user.getId()),
                        clubAdminIds.contains(user.getId())))
                .toList();
        return PageQuery.envelope(items, resolvedPage, resolvedSize, total);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    @Transactional
    public ClubResponse createClub(CreateClubRequest request, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        if (!userAccessService.isAdmin(actor)) {
            throw new ForbiddenException("error.auth.forbidden", new Object[0], "Only a platform admin can create a club.");
        }
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isBlank()) {
            throw new BadRequestException("validation.club.name.required", new Object[0], "Club name is required.");
        }
        Club club = new Club();
        club.setName(name);
        club.setShortName(request.shortName());
        club.setLogoUrl(request.logoUrl());
        club.setCreatedByUserId(actor.getId());
        Club saved = clubRepository.save(club);
        auditEventService.record(
                "CLUB_CREATED",
                actor.getId(),
                "CLUB",
                saved.getId().toString(),
                "name=" + saved.getName());
        log.atInfo()
                .setMessage("Created club {}")
                .addArgument(saved.getId())
                .addKeyValue("clubId", saved.getId())
                .addKeyValue("clubName", saved.getName())
                .log();
        return toResponse(saved, actor);
    }

    @Transactional
    public TeamResponse createTeamInClub(UUID clubId, CreateTeamRequest request, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        if (!clubRepository.existsById(clubId)) {
            throw new NotFoundException(
                    "error.club.not_found", new Object[]{clubId}, "Club not found: " + clubId);
        }
        userAccessService.requireClubAdmin(actor, clubId);
        CreateTeamRequest forced = new CreateTeamRequest(
                request.name(),
                request.shortName(),
                request.logoUrl(),
                clubId);
        return teamService.createTeam(forced, actor);
    }

    @Transactional
    public ClubResponse updateClub(UUID id, UpdateClubRequest request, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        Club club = clubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        "error.club.not_found", new Object[]{id}, "Club not found: " + id));
        userAccessService.requireClubAdmin(actor, id);
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isBlank()) {
            throw new BadRequestException("validation.club.name.required", new Object[0], "Club name is required.");
        }
        club.setName(name);
        club.setShortName(request.shortName());
        club.setLogoUrl(request.logoUrl());
        Club saved = clubRepository.save(club);
        auditEventService.record(
                "CLUB_UPDATED",
                actor.getId(),
                "CLUB",
                saved.getId().toString(),
                "name=" + saved.getName());
        return toResponse(saved, actor);
    }

    @Transactional
    public void deleteClub(UUID id, Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        Club club = clubRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        "error.club.not_found", new Object[]{id}, "Club not found: " + id));
        userAccessService.requireClubAdmin(actor, id);
        var teams = teamRepository.findByClub_Id(id);
        if (!teams.isEmpty()) {
            throw new ConflictException(
                    "error.club.has_teams",
                    new Object[]{teams.size()},
                    "Club still has teams: " + teams.size());
        }
        clubRepository.delete(club);
        auditEventService.record(
                "CLUB_DELETED",
                actor.getId(),
                "CLUB",
                id.toString(),
                "name=" + club.getName());
        log.atInfo()
                .setMessage("Deleted club {}")
                .addArgument(id)
                .addKeyValue("clubId", id)
                .log();
    }

    private ClubResponse toResponse(Club club, User actor) {
        return toResponse(club, userAccessService.isClubAdmin(actor, club.getId()));
    }

    private ClubResponse toResponse(Club club, boolean clubAdmin) {
        return new ClubResponse(
                club.getId(),
                club.getName(),
                club.getShortName(),
                club.getLogoUrl(),
                club.getCreatedAt(),
                clubAdmin);
    }
}
