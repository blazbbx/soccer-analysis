package com.example.footballanalysis.model.responses;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * This is what we send to the frontend when a user is queried.
 * The password is never included!
 * teams: filled in only for Player and Coach, null for Admin/Fan.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserResponse(
        UUID id,
        String email,
        String firstName,
        String lastName,
        LocalDateTime createdAt,
        List<TeamInfo> teams,
        /** Platform admin in Keycloak. Only the user lists fill it; elsewhere it is left out. */
        Boolean platformAdmin,
        /** Admin of the club whose user list this is. Only the club user list fills it. */
        Boolean clubAdmin) {

    public UserResponse(UUID id, String email, String firstName, String lastName,
                        LocalDateTime createdAt, List<TeamInfo> teams) {
        this(id, email, firstName, lastName, createdAt, teams, null, null);
    }

    /** Minimal data of a team – appears only in the Player/Coach response */
    public record TeamInfo(UUID id, String name) {}
}
