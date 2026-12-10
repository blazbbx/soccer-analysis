package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.Club;
import com.example.footballanalysis.model.db.MedicalSubmitterRole;
import com.example.footballanalysis.model.db.PlayerParentId;
import com.example.footballanalysis.model.db.PlayerProfile;
import com.example.footballanalysis.model.db.Team;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.repository.MedicalClubAcceptanceRepository;
import com.example.footballanalysis.repository.PlayerParentRepository;
import com.example.footballanalysis.repository.PlayerProfileRepository;
import com.example.footballanalysis.repository.TeamMembershipQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Who may see or manage a child's sport medical certificate. The parent does not depend on the club.
 * A club admin and a coach only reach a child through a club or team where the certificate is required and whose club
 * is ready: another club's requirement opens nothing. Reaching lets them enter a certificate; seeing the child's one
 * certificate also needs the family's acceptance of that club's notice (docs/tervek/sportorvosi-egyszerusites.md,
 * 6. szelet). The platform admin is none of these, even with a club
 * admin or coach hat, and has no sport medical access at all. Its own child is the exception, as for any parent. From
 * 18 the player manages its own paper, and the parent sees sport medical data only with the player's permission.
 */
@Service
@RequiredArgsConstructor
public class MedicalAccessService {

    private final UserAccessService userAccessService;
    private final PlayerParentRepository playerParentRepository;
    private final TeamMembershipQuery teamMembershipQuery;
    private final MedicalRequirementService medicalRequirementService;
    private final PlayerProfileRepository playerProfileRepository;
    private final MedicalAgePolicy agePolicy;
    private final MedicalClubAcceptanceRepository acceptanceRepository;

    /**
     * A parent of the profile, for sport medical purposes: of a minor always, of an adult only with the player's
     * permission. The rest of the parent link (rides, attendance) does not depend on this.
     */
    public boolean isParent(User actor, UUID profileId) {
        if (!isParentOfRecord(actor, profileId)) {
            return false;
        }
        PlayerProfile profile = playerProfileRepository.findById(profileId).orElse(null);
        return profile != null && (agePolicy.isMinor(profile) || profile.isMedicalParentAccessAllowed());
    }

    /** The {@code player_parents} row alone, regardless of age. */
    public boolean isParentOfRecord(User actor, UUID profileId) {
        return actor != null && actor.getId() != null && profileId != null
                && playerParentRepository.existsById(new PlayerParentId(actor.getId(), profileId));
    }

    public boolean isMinor(PlayerProfile profile) {
        return agePolicy.isMinor(profile);
    }

    public boolean isAdmin(User actor) {
        return userAccessService.isAdmin(actor);
    }

    /**
     * A club admin of a club that reaches the child: the club has an ON team with this profile on the roster and is
     * ready. It may enter a certificate; seeing one needs {@link #isClubAdminSeeing}.
     */
    public boolean isClubAdminRequiringProfile(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.CLUB_ADMIN, false, false);
    }

    /** {@link #isClubAdminRequiringProfile}, through a club whose notice the family accepted: it sees the certificate. */
    public boolean isClubAdminSeeing(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.CLUB_ADMIN, false, true);
    }

    /**
     * {@link #isClubAdminSeeing}, through a team that asks for the redacted copy. Only this admin opens the file: an
     * admin whose club asks for the date only sees the result and the date.
     */
    public boolean isClubAdminRequiringFile(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.CLUB_ADMIN, true, true);
    }

    /** A coach of an ON team with this profile on the roster, in a ready club. It may enter a certificate. */
    public boolean isCoachRequiringProfile(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.COACH, false, false);
    }

    /** {@link #isCoachRequiringProfile}, in a club whose notice the family accepted: it sees the dates. */
    public boolean isCoachSeeing(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.COACH, false, true);
    }

    /**
     * {@link #isCoachSeeing}, on a team that asks for the redacted copy, in a club that lets its coaches open the file.
     * Another club's switch opens nothing.
     */
    public boolean isCoachWithFileAccess(User actor, UUID profileId) {
        return reaches(actor, profileId, Via.COACH, true, true);
    }

    /** The clubs whose notice the family accepted for this child. */
    public Set<UUID> acceptedClubIds(UUID profileId) {
        return profileId == null ? Set.of() : acceptanceRepository.findClubIdsByProfileId(profileId);
    }

    /** How a club admin or a coach reaches a child: through a club it runs, or a team it coaches. */
    private enum Via {
        CLUB_ADMIN,
        COACH
    }

    /**
     * The one check behind the club admin's and the coach's access: an ON team of the child in a ready club, reached
     * through the caller's club ({@code CLUB_ADMIN}) or team ({@code COACH}). With {@code file}, only a team that asks
     * for the redacted copy, and for a coach one whose club lets its coaches open it. With {@code accepted}, only a club
     * whose notice the family accepted. The roster and the acceptances are read once.
     */
    private boolean reaches(User actor, UUID profileId, Via via, boolean file, boolean accepted) {
        boolean hat = via == Via.CLUB_ADMIN ? isClubAdminHat(actor) : isCoachHat(actor);
        if (profileId == null || !hat) {
            return false;
        }
        List<Team> teams = medicalRequirementService.requiringTeams(profileId);
        Set<UUID> ready = readyClubIds(teams);
        if (accepted) {
            ready.retainAll(acceptedClubIds(profileId));
        }
        Set<UUID> clubsChecked = new HashSet<>();
        for (Team team : teams) {
            Club club = team.getClub();
            if (club == null || !ready.contains(club.getId())) {
                continue;
            }
            if (file && !(MedicalRequirementService.asksForFile(team)
                    && (via == Via.CLUB_ADMIN || club.isMedicalCoachFileAccess()))) {
                continue;
            }
            boolean through = via == Via.CLUB_ADMIN
                    ? clubsChecked.add(club.getId()) && userAccessService.isClubAdmin(actor, club.getId())
                    : teamMembershipQuery.isCoachOnTeam(actor.getId(), team.getId());
            if (through) {
                return true;
            }
        }
        return false;
    }

    private Set<UUID> readyClubIds(List<Team> requiringTeams) {
        Set<UUID> ready = new HashSet<>();
        medicalRequirementService.readyClubsAmong(requiringTeams).forEach(club -> ready.add(club.getId()));
        return ready;
    }

    /**
     * The clubs this club admin or coach acts through: as club admin the ready requiring clubs it runs, as coach the
     * ready clubs of its requiring teams. Its own entry counts as their acceptance, and is checked against their file
     * mode.
     */
    public Set<UUID> actorClubsFor(User actor, UUID profileId) {
        Set<UUID> clubs = new LinkedHashSet<>(clubAdminClubsFor(actor, profileId));
        if (isCoachHat(actor)) {
            List<Team> teams = medicalRequirementService.requiringTeams(profileId);
            Set<UUID> ready = readyClubIds(teams);
            for (Team team : teams) {
                if (team.getClub() != null && ready.contains(team.getClub().getId())
                        && teamMembershipQuery.isCoachOnTeam(actor.getId(), team.getId())) {
                    clubs.add(team.getClub().getId());
                }
            }
        }
        return clubs;
    }

    /**
     * The clubs of {@link #actorClubsFor} whose notice the family accepted: the only clubs this caller sees the
     * certificate and verifies through.
     */
    public Set<UUID> acceptedActorClubsFor(User actor, UUID profileId) {
        Set<UUID> clubs = actorClubsFor(actor, profileId);
        if (clubs.isEmpty()) {
            return clubs;
        }
        clubs.retainAll(acceptedClubIds(profileId));
        return clubs;
    }

    /** The ready requiring clubs this club admin runs; empty for anyone else and for the platform admin. */
    public Set<UUID> clubAdminClubsFor(User actor, UUID profileId) {
        if (!isClubAdminHat(actor)) {
            return Set.of();
        }
        Set<UUID> clubs = new LinkedHashSet<>();
        medicalRequirementService.readyRequiringClubs(profileId).stream()
                .map(Club::getId)
                .filter(clubId -> userAccessService.isClubAdmin(actor, clubId))
                .forEach(clubs::add);
        return clubs;
    }

    /**
     * Who may accept a further club's notice for the child: those who submit in the child's name. The parent (of a
     * minor, or of an adult who allowed it), the adult player, and the child with the upload right. Not a club: the
     * data is the family's to give.
     */
    public boolean canAcceptClubs(User actor, PlayerProfile profile) {
        return isParent(actor, profile.getId()) || isUploadingPlayer(actor, profile);
    }

    /** The club admin hat, unless the caller chose another view ({@link MedicalView}). */
    private boolean isClubAdminHat(User actor) {
        return actor != null && MedicalView.allows(UserRole.CLUB_ADMIN)
                && userAccessService.hasHat(actor, UserRole.CLUB_ADMIN) && !isAdmin(actor);
    }

    /** The coach hat, unless the caller chose another view ({@link MedicalView}). */
    private boolean isCoachHat(User actor) {
        return actor != null && actor.getId() != null && MedicalView.allows(UserRole.COACH)
                && userAccessService.hasHat(actor, UserRole.COACH) && !isAdmin(actor);
    }

    public boolean isLinkedPlayer(User actor, PlayerProfile profile) {
        return actor != null && actor.getId() != null && profile != null && profile.getLinkedUser() != null
                && actor.getId().equals(profile.getLinkedUser().getId());
    }

    /** The linked account of an adult player: it manages its own paper, no upload right needed. */
    public boolean isAdultLinkedPlayer(User actor, PlayerProfile profile) {
        return isLinkedPlayer(actor, profile) && !agePolicy.isMinor(profile);
    }

    /** The linked child account with the upload right switched on, or an adult player's own account. */
    public boolean isUploadingPlayer(User actor, PlayerProfile profile) {
        return isLinkedPlayer(actor, profile) && (profile.isCanUploadMedical() || !agePolicy.isMinor(profile));
    }

    /**
     * The parent or the club admin of a requiring club: they submit, replace, withdraw, open the file,
     * and set the child's upload right. The platform admin is not a manager.
     */
    public Optional<MedicalSubmitterRole> managerRole(User actor, UUID profileId) {
        if (isParent(actor, profileId)) {
            return Optional.of(MedicalSubmitterRole.PARENT);
        }
        if (isClubAdminRequiringProfile(actor, profileId)) {
            return Optional.of(MedicalSubmitterRole.CLUB_ADMIN);
        }
        return Optional.empty();
    }

    /**
     * {@link #managerRole}, PLAYER for the child's own account with the upload right on, or COACH for a coach of an ON
     * team. The service lets the coach through only where the file is asked for.
     */
    public Optional<MedicalSubmitterRole> submitterRole(User actor, PlayerProfile profile) {
        Optional<MedicalSubmitterRole> manager = managerRole(actor, profile.getId());
        if (manager.isPresent()) {
            return manager;
        }
        if (isUploadingPlayer(actor, profile)) {
            return Optional.of(MedicalSubmitterRole.PLAYER);
        }
        return isCoachRequiringProfile(actor, profile.getId()) ? Optional.of(MedicalSubmitterRole.COACH) : Optional.empty();
    }
}
