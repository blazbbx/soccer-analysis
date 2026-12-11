package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.BadRequestException;
import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.FieldConflictException;
import com.example.footballanalysis.exception.NotFoundException;
import com.example.footballanalysis.model.db.InviteKind;
import com.example.footballanalysis.model.db.PlayerProfile;
import com.example.footballanalysis.model.db.TeamInvite;
import com.example.footballanalysis.model.db.user.*;
import com.example.footballanalysis.model.requests.CreateChildLoginRequest;
import com.example.footballanalysis.model.requests.RegisterUserRequest;
import com.example.footballanalysis.model.responses.UserResponse;
import com.example.footballanalysis.repository.PlayerProfileRepository;
import com.example.footballanalysis.repository.TeamInviteRepository;
import com.example.footballanalysis.repository.TeamMembershipQuery;
import com.example.footballanalysis.repository.TeamRepository;
import com.example.footballanalysis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserRegistrationService {

    private final UserRepository userRepository;
    private final TeamInviteRepository teamInviteRepository;
    private final KeycloakUserAdminService keycloakUserAdminService;
    private final AuditEventService auditEventService;
    private final PlayerProfileRepository playerProfileRepository;
    private final PlayerParentService playerParentService;
    private final TeamInviteService teamInviteService;
    private final ParentInviteService parentInviteService;
    private final ClubAdminInviteService clubAdminInviteService;
    private final TeamMembershipQuery teamMembershipQuery;
    private final TeamRepository teamRepository;

    /**
     * Performs the registration of a new user and the validation of its invitation to a team.
     * Checks that the invitation token is valid, creates the user in Keycloak and in the local
     * database, then assigns the user to the team according to the appropriate role (player, coach, fan).
     * In case of an error it reverts (deletes) the Keycloak registration.
     *
     * @param request the data required for the registration (for example e-mail, password, name, invitation token)
     * @return the data of the registered and saved user
     * @throws FieldConflictException if somebody has already registered with the given e-mail address
     * @throws RuntimeException in case of various custom exceptions (e.g. expired token), which triggers the deletion of the Keycloak account
     */
    @Transactional
    public UserResponse registerWithInvite(RegisterUserRequest request) {
        log.debug("Registration attempt with invite token.");
        Optional<TeamInvite> found = teamInviteRepository.findByTokenForUpdate(request.inviteToken());
        if (found.isEmpty() || found.get().getTeam() == null) {
            requireOwnName(request);
            if (parentInviteService.hasToken(request.inviteToken())) {
                return parentInviteService.register(request);
            }
            return clubAdminInviteService.register(request);
        }
        TeamInvite invite = findActiveInvite(request.inviteToken());
        boolean deferChild = defersChildDetails(invite);
        if (!deferChild) {
            teamInviteService.validateAcceptance(invite, request.acceptance());
        }

        // A child-login invite belongs to one player profile, so the account takes that profile's name and the
        // registration cannot rename the child on the roster. Whatever name the request carries is ignored.
        String firstName;
        String lastName;
        PlayerProfile childProfile = childLoginProfile(invite);
        if (childProfile != null) {
            firstName = resolveAccountName(null, childProfile.getFirstName());
            lastName = resolveAccountName(null, childProfile.getLastName());
        } else {
            requireOwnName(request);
            firstName = request.firstName().trim();
            lastName = request.lastName().trim();
        }

        if (userRepository.findByEmail(request.email()).isPresent()) {
            throw new FieldConflictException("email",
                    "error.user.email.conflict", new Object[]{request.email()},
                    "Email already in use: " + request.email());
        }

        log.debug("Creating user in Keycloak...");
        String keycloakUserId = keycloakUserAdminService.createUser(
                request.email().trim(),
                firstName,
                lastName,
                request.password(),
                invite.getInvitedRole()
        );
        log.info("Keycloak user created with ID: {}", keycloakUserId);

        try {
            User user = buildUser(invite.getInvitedRole());
            user.setId(UUID.fromString(keycloakUserId));
            user.setEmail(request.email().trim());
            user.setFirstName(firstName);
            user.setLastName(lastName);

            log.debug("Saving user to local database and adding to team...");
            User savedUser = userRepository.save(user);
            if (deferChild) {
                invite.setUsedCount(invite.getUsedCount() + 1);
                invite.reserveRegistration(savedUser.getId());
                teamInviteRepository.save(invite);
                auditEventService.record(
                        "PARENT_REGISTERED",
                        savedUser.getId(),
                        "TEAM",
                        invite.getTeam().getId().toString(),
                        "flow=registration-pending, inviteId=" + invite.getId()
                                + ", usedCount=" + invite.getUsedCount() + "/" + invite.getMaxUses());
                log.info("Parent {} registered. Child details stay on the invite token.", savedUser.getId());
                return toResponse(savedUser);
            }
            teamInviteService.fulfillInvite(invite, savedUser, request.acceptance());

            invite.setUsedCount(invite.getUsedCount() + 1);
            teamInviteRepository.save(invite);
            auditEventService.record(
                    "TEAM_INVITE_ACCEPTED",
                    savedUser.getId(),
                    "TEAM",
                    invite.getTeam().getId().toString(),
                    "flow=registration, inviteId=" + invite.getId()
                            + ", createdBy=" + invite.getCreatedByUserId()
                            + ", invitedRole=" + invite.getInvitedRole()
                            + ", usedCount=" + invite.getUsedCount() + "/" + invite.getMaxUses()
            );

            log.info("User {} successfully registered and added to team {}", savedUser.getId(), invite.getTeam().getId());
            return toResponse(savedUser);
        } catch (RuntimeException ex) {
            cleanupCreatedKeycloakUser(keycloakUserId);
            throw ex;
        }
    }

    /**
     * Szülő vagy admin a gyerek profiljához Keycloak + helyi PLAYER fiókot hoz létre,
     * és összeköti a keretprofillal. Meghívó link nélkül, a szülő sessionjéből.
     */
    @Transactional
    public UserResponse createChildLogin(UUID profileId, CreateChildLoginRequest request, User actor) {
        PlayerProfile profile = teamInviteService.requireEligibleChildLogin(profileId, actor);
        String email = request.email().trim();
        if (actor.getEmail() != null && actor.getEmail().equalsIgnoreCase(email)) {
            throw new FieldConflictException(
                    "email",
                    "error.player_profile.child_email_own",
                    new Object[0],
                    "Use a different email for the child's login.");
        }
        if (userRepository.findByEmail(email).isPresent()) {
            throw new FieldConflictException("email",
                    "error.user.email.conflict", new Object[]{email},
                    "Email already in use: " + email);
        }

        String firstName = resolveAccountName(request.firstName(), profile.getFirstName());
        String lastName = resolveAccountName(request.lastName(), profile.getLastName());

        String keycloakUserId = keycloakUserAdminService.createUser(
                email,
                firstName,
                lastName,
                request.password(),
                UserRole.PLAYER
        );
        try {
            User child = new User();
            child.setId(UUID.fromString(keycloakUserId));
            child.setEmail(email);
            child.setFirstName(firstName);
            child.setLastName(lastName);
            User savedUser = userRepository.save(child);
            playerParentService.attachChildLogin(savedUser, profile);
            auditEventService.record(
                    "CHILD_LOGIN_CREATED",
                    actor.getId(),
                    "PLAYER_PROFILE",
                    profile.getId().toString(),
                    "childUserId=" + savedUser.getId()
            );
            return toResponse(savedUser);
        } catch (RuntimeException ex) {
            cleanupCreatedKeycloakUser(keycloakUserId);
            throw ex;
        }
    }

    private static String resolveAccountName(String requested, String profileValue) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        if (profileValue != null && !profileValue.isBlank()) {
            return profileValue.trim();
        }
        throw new BadRequestException(
                "error.team.invite.child_required",
                new Object[0],
                "Child name is required.");
    }

    /**
     * Törli a Keycloak-ból az újonnan létrehozott felhasználót abban az esetben, ha
     * a folyamat közben (például a helyi adatbázisba való mentéskor) valamilyen hiba történt.
     * 
     * @param keycloakUserId a törlendő Keycloak fiók azonosítója
     */
    private void cleanupCreatedKeycloakUser(String keycloakUserId) {
        if (keycloakUserId == null || keycloakUserId.isBlank()) {
            return;
        }

        try {
            log.warn("Executing Keycloak user cleanup for ID: {}", keycloakUserId);
            keycloakUserAdminService.deleteUser(keycloakUserId);
            log.info("Keycloak user cleanup successful for ID: {}", keycloakUserId);
        } catch (RuntimeException cleanupEx) {
            log.error("Failed to delete Keycloak user during cleanup. ID: {}", keycloakUserId, cleanupEx);
            // best-effort cleanup: the original error is more important than the deletion error
        }
    }

    /** The profile a child-login invite was made for, or null for every other invite. */
    private static PlayerProfile childLoginProfile(TeamInvite invite) {
        InviteKind kind = invite.getInviteKind() != null
                ? invite.getInviteKind()
                : InviteKind.fromRole(invite.getInvitedRole());
        return kind == InviteKind.CHILD_LOGIN ? invite.getPlayerProfile() : null;
    }

    /** The request validation lets the name through empty for the child-login invite; the other invites need it. */
    private static void requireOwnName(RegisterUserRequest request) {
        if (request.firstName() == null || request.firstName().isBlank()) {
            throw new BadRequestException("validation.firstName.required", new Object[0], "First name is required.");
        }
        if (request.lastName() == null || request.lastName().isBlank()) {
            throw new BadRequestException("validation.lastName.required", new Object[0], "Last name is required.");
        }
    }

    private boolean defersChildDetails(TeamInvite invite) {
        if (invite.getPlayerProfile() != null) {
            return false;
        }
        InviteKind kind = invite.getInviteKind() != null
                ? invite.getInviteKind()
                : InviteKind.fromRole(invite.getInvitedRole());
        return kind == InviteKind.PARENT;
    }

    /**
     * Finds the invitation token in the database and validates its validity.
     * Checks that the token exists, that it has not expired yet,
     * and that it still has a usable occasion left (it is not exhausted).
     *
     * @param token the 16-character identifier in the invitation link
     * @return the found and active TeamInvite entity
     * @throws NotFoundException if the invitation cannot be found
     * @throws BadRequestException if the invitation has expired or all of its uses have already been spent
     */
    private TeamInvite findActiveInvite(String token) {
        log.debug("Validating invite token...");
        TeamInvite invite = teamInviteRepository.findByTokenForUpdate(token)
                .orElseThrow(() -> new NotFoundException("error.team.invite.not_found", new Object[0], "Invite not found."));

        if (invite.isExpired()) {
            throw new BadRequestException("error.team.invite.expired", new Object[]{invite.getId()}, "This invite link has expired. inviteId=" + invite.getId());
        }
        if (invite.isExhausted()) {
            throw new BadRequestException("error.team.invite.exhausted", new Object[]{invite.getId()}, "This invite link has already been used. inviteId=" + invite.getId());
        }

        log.debug("Invite token valid for team: {}", invite.getTeam().getId());
        return invite;
    }

    /**
     * Új, még el nem mentett fiók egy meghívóhoz. A szerepkör csak a Keycloakba kerül;
     * itt csak azt ellenőrizzük, hogy meghívóval létrehozható-e.
     *
     * @param role az elvárt szerepkör a meghívó alapján
     * @return az inicializált, még adatbázisba nem mentett User példány
     * @throws ConflictException ha meghívó alapján adminisztrátort próbálnának létrehozni
     */
    private User buildUser(UserRole role) {
        return switch (role) {
            case PLAYER, COACH, FAN, PARENT -> new User();
            case ADMIN, CLUB_ADMIN -> throw new ConflictException("error.team.invite.invalid_role", new Object[]{role}, "Invites cannot be created for " + role + " users.");
        };
    }

    /**
     * Adds the newly registered user to the team named in the invitation,
     * delegating this to the appropriate method of the TeamService based on the role.
     *
     * @param invite the validated invitation entity
     * @param user the JPA user entity already saved to the database
     */
    /**
     * Converts a database JPA User entity into the UserResponse DTO object
     * used for the response, generating the list of teams as well.
     *
     * @param user the User entity coming from the database
     * @return the DTO object that can be returned on the REST interface
     */
    private UserResponse toResponse(User user) {
        java.util.LinkedHashSet<UUID> ids = new java.util.LinkedHashSet<>();
        ids.addAll(teamMembershipQuery.findCoachTeamIds(user.getId()));
        ids.addAll(teamMembershipQuery.findFanTeamIds(user.getId()));
        ids.addAll(playerProfileRepository.findTeamIdsByLinkedUserId(user.getId()));
        List<UserResponse.TeamInfo> teams = ids.isEmpty()
                ? null
                : teamRepository.findAllById(ids).stream()
                        .map(team -> new UserResponse.TeamInfo(team.getId(), team.getName()))
                        .toList();

        return new UserResponse(user.getId(), user.getEmail(), user.getFirstName(), user.getLastName(), user.getCreatedAt(), teams);
    }
}