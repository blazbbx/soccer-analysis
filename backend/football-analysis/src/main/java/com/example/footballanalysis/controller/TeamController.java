package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.requests.CreatePlayerProfileRequest;
import com.example.footballanalysis.model.requests.CreateTeamRequest;
import com.example.footballanalysis.model.requests.UpdateTeamRequest;
import com.example.footballanalysis.model.responses.TeamCatalogResponse;
import com.example.footballanalysis.model.responses.TeamResponse;
import com.example.footballanalysis.service.TeamService;
import com.example.footballanalysis.service.UserAccessService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;

@Tag(name = "Teams", description = "csapatkezelés API végpontjai")
@RestController
@RequestMapping(value = "/api/teams",produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class TeamController {

    private final TeamService teamService;
    private final UserAccessService userAccessService;

    /**
     * Returns the teams of the signed-in user.
     *
     * @param jwt the authentication token, from which the service determines the teams belonging to the user
     * @return the list of teams belonging to the user
     */
    @GetMapping({"", "/me"})
    public ResponseEntity<List<TeamResponse>> getMyTeams(@AuthenticationPrincipal Jwt jwt,
                                                          @RequestParam UserRole view) {
        return ResponseEntity.ok(teamService.getMyTeams(jwt, view));
    }

    /**
     * Könnyű csapatlista. {@code page} vagy {@code size} mellett lapozható, enélkül a választók rövid összesítője.
     * A {@code q} a névre, a rövid névre és a klubnévre keres.
     */
    @GetMapping("/catalog")
    public ResponseEntity<TeamCatalogResponse> listCatalog(@AuthenticationPrincipal Jwt jwt,
                                                            @RequestParam UserRole view,
                                                            @RequestParam(required = false) String q,
                                                            @RequestParam(name = "page", required = false) Integer page,
                                                            @RequestParam(name = "size", required = false) Integer size) {
        return ResponseEntity.ok(teamService.listCatalog(jwt, view, q, page, size));
    }

    /**
     * Gets a single team by ID.
     *
     * @param id the unique ID of the team to be fetched
     * @return the data of the fetched team
     */
    @GetMapping("/{id}")
    public ResponseEntity<TeamResponse> getTeam(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(teamService.getTeam(id, actor));
    }

    /**
     * Creates a new team.
     *
     * @param jwt the authentication token
     * @param request the data needed to create the new team
     * @return the data of the created team
     */
    @Operation(summary = "Új csapat létrehozása")
    @PostMapping
    public ResponseEntity<TeamResponse> createTeam(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateTeamRequest request) {
        return ResponseEntity.ok(teamService.createTeam(request, jwt));
    }

    /**
     * Updates the data of an existing team.
     *
     * @param id the ID of the team to be updated
     * @param request the data to be updated
     * @param jwt the JWT of the authenticated user
     * @return the data of the updated team
     */
    @PutMapping("/{id}")
    public ResponseEntity<TeamResponse> updateTeam(@PathVariable UUID id,
                                                   @Valid @RequestBody UpdateTeamRequest request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(teamService.updateTeam(id, request, actor));
    }

    /**
     * Deletes a team.
     *
     * @param id the ID of the team to be deleted
     * @param jwt the JWT of the authenticated user
     * @return an empty response after a successful deletion
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTeam(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.deleteTeam(id, actor);
        return ResponseEntity.noContent().build();
    }

    // ── Player management ─────────────────────────────────────────────────────

    /**
     * Adds a player to the team.
     *
     * @param teamId the ID of the team
     * @param playerId the ID of the player to be added
     * @return an empty response after a successful addition
     */
    @Operation(summary = "Login nélküli játékosprofil a csapat keretére")
    @PostMapping("/{teamId}/player-profiles")
    public ResponseEntity<Void> createPlayerProfile(@PathVariable UUID teamId,
                                                     @Valid @RequestBody CreatePlayerProfileRequest request,
                                                     @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.createPlayerProfile(teamId, request, actor);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{teamId}/players/{playerId}")
    public ResponseEntity<Void> addPlayer(@PathVariable UUID teamId, @PathVariable UUID playerId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.addPlayerToTeam(teamId, playerId, actor);
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a player from the team.
     *
     * @param teamId a csapat azonosítója
     * @param playerId az eltávolítandó játékosprofil azonosítója
     * @return üres válasz a sikeres eltávolítás után
     */
    @DeleteMapping("/{teamId}/players/{playerId}")
    public ResponseEntity<Void> removePlayer(@PathVariable UUID teamId, @PathVariable UUID playerId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.removePlayerFromTeam(teamId, playerId, actor);
        return ResponseEntity.noContent().build();
    }

    // ── Coach management ──────────────────────────────────────────────────────

    /**
     * Adds a coach to the team.
     *
     * @param teamId the ID of the team
     * @param coachId the ID of the coach to be added
     * @return an empty response after a successful addition
     */
    @PostMapping("/{teamId}/coaches/{coachId}")
    public ResponseEntity<Void> addCoach(@PathVariable UUID teamId, @PathVariable UUID coachId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.addCoachToTeam(teamId, coachId, actor);
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a coach from the team.
     *
     * @param teamId the ID of the team
     * @param coachId the ID of the coach to be removed
     * @return an empty response after a successful removal
     */
    @DeleteMapping("/{teamId}/coaches/{coachId}")
    public ResponseEntity<Void> removeCoach(@PathVariable UUID teamId, @PathVariable UUID coachId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.removeCoachFromTeam(teamId, coachId, actor);
        return ResponseEntity.noContent().build();
    }

    // ── Fan management ──────────────────────────────────────────────────────

    /**
     * Adds a fan to the team.
     *
     * @param teamId the ID of the team
     * @param fanId the ID of the fan to be added
     * @return an empty response after a successful addition
     */
    @PostMapping("/{teamId}/fans/{fanId}")
    public ResponseEntity<Void> addFan(@PathVariable UUID teamId, @PathVariable UUID fanId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.addFanToTeam(teamId, fanId, actor);
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a fan from the team.
     *
     * @param teamId the ID of the team
     * @param fanId the ID of the fan to be removed
     * @return an empty response after a successful removal
     */
    @DeleteMapping("/{teamId}/fans/{fanId}")
    public ResponseEntity<Void> removeFan(@PathVariable UUID teamId, @PathVariable UUID fanId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.removeFanFromTeam(teamId, fanId, actor);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{teamId}/parents/{parentId}")
    public ResponseEntity<Void> removeParent(@PathVariable UUID teamId, @PathVariable UUID parentId, @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        teamService.removeParentFromTeam(teamId, parentId, actor);
        return ResponseEntity.noContent().build();
    }
}
