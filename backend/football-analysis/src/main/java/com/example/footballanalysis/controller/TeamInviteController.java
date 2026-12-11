package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;
import com.example.footballanalysis.model.requests.AcceptInviteRequest;
import com.example.footballanalysis.model.responses.InviteTokenResponse;
import com.example.footballanalysis.model.responses.TeamInviteResponse;
import com.example.footballanalysis.service.TeamInviteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import com.example.footballanalysis.service.UserAccessService;

import java.util.UUID;

@Tag(name = "Team Invitations", description = "csapatmeghívó API végpontjai")
@RestController
@RequestMapping(value="/api",produces = MediaType.APPLICATION_JSON_VALUE)
public class TeamInviteController {

    private final TeamInviteService teamInviteService;
    private final UserAccessService userAccessService;

    /**
     * Constructor of the TeamInviteController class.
     *
     * @param teamInviteService the service that manages the team invitations
     */
    public TeamInviteController(TeamInviteService teamInviteService, UserAccessService userAccessService) {
        this.teamInviteService = teamInviteService;
        this.userAccessService = userAccessService;
    }

    /**
     * Creates an invitation token for a given team.
     * Available only to users with the 'COACH', 'PLAYER' or 'ADMIN' authority.
     * Specifying the invited role is mandatory.
     *
     * @param teamId the unique ID of the team (UUID)
     * @param role the role of the invited user (optional)
     * @param jwt the JWT of the authenticated user who initiated the request
     * @return a response containing the generated invitation token
     */
    @Operation(summary = "Meghívó token létrehozása egy csapathoz")
    @PostMapping( "/team-invites/{teamId}/invites")
    public ResponseEntity<InviteTokenResponse> createInvite(@PathVariable UUID teamId,
                                                            @RequestParam(name = "role") UserRole role,
                                                            @RequestParam(name = "view") UserRole view,
                                                            @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(teamInviteService.generateInviteToken(teamId, actor, role, view));
    }

    /**
     * Gets the details and validity of an invitation link by the given token.
     *
     * @param token the unique security token of the invitation
     * @return a response containing the data and the validity of the invitation
     */
    @Operation(summary = "Meghívó link részleteinek lekérése")
    @GetMapping("/team-invites/{token}")
    public ResponseEntity<TeamInviteResponse> getInvite(@PathVariable String token) {
        return ResponseEntity.ok(teamInviteService.getInvite(token));
    }

    /**
     * Joins the team by accepting a valid invitation link (token).
     *
     * @param token the unique security token of the invitation
     * @param jwt the JWT of the authenticated, newly joining user
     * @return a response containing the details of the successful join and the data of the team
     */
    @Operation(summary = "Csatlakozás meghívó linkkel")
    @PostMapping("/team-invites/{token}/accept")
    public ResponseEntity<TeamInviteResponse> acceptInvite(@PathVariable String token,
                                                           @RequestBody(required = false) AcceptInviteRequest details,
                                                           @AuthenticationPrincipal Jwt jwt) {
        User actor = userAccessService.resolveCurrentUser(jwt);
        return ResponseEntity.ok(teamInviteService.acceptInvite(token, actor, details));
    }
}