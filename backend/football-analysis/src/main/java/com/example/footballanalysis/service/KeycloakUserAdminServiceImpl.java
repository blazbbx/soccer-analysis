package com.example.footballanalysis.service;

import com.example.footballanalysis.exception.ConflictException;
import com.example.footballanalysis.exception.ExternalServiceException;
import com.example.footballanalysis.model.db.user.UserRole;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class KeycloakUserAdminServiceImpl implements KeycloakUserAdminService {

    private final Keycloak keycloak;
    private final String realm;
    private final String clientId;

    public KeycloakUserAdminServiceImpl(
            Keycloak keycloak,
            @Value("${idp.keycloak.realm}") String realm,
            @Value("${idp.keycloak.client-id}") String clientId) {
        this.keycloak = keycloak;
        this.realm = realm;
        this.clientId = clientId;
    }

    /**
     * Creates a new user in the Keycloak Identity Provider (IDP) system.
     * Sets the basic data of the user, the credentials (password) and assigns
     * the appropriate client-level role.
     *
     * @param email the e-mail address of the user (which will also be the username)
     * @param firstName the first name of the user
     * @param lastName the last name of the user
     * @param rawPassword the raw, unencrypted password of the user, which Keycloak will encrypt
     * @param role the authorization role to be assigned to the user
     * @return the unique ID (external ID) of the created Keycloak user
     * @throws ConflictException if a user with the given e-mail address already exists
     * @throws ExternalServiceException if Keycloak returns some other error or HTTP status code during the creation
     */
    @Override
    public String createUser(String email, String firstName, String lastName, String rawPassword, UserRole role) {
        UserRepresentation representation = new UserRepresentation();
        representation.setUsername(email);
        representation.setEmail(email);
        representation.setFirstName(firstName);
        representation.setLastName(lastName);
        representation.setEnabled(true);

        CredentialRepresentation credential = new CredentialRepresentation();
        credential.setType(CredentialRepresentation.PASSWORD);
        credential.setValue(rawPassword);
        credential.setTemporary(false);
        representation.setCredentials(List.of(credential));

        String createdUserId = null;

        try (Response response = keycloak.realm(realm).users().create(representation)) {
            int status = response.getStatus();
            if (status == Response.Status.CONFLICT.getStatusCode()) {
                throw new ConflictException("error.user.email.conflict", new Object[]{email}, "Email already in use: " + email);
            }
            if (status != Response.Status.CREATED.getStatusCode()) {
                throw new ExternalServiceException(
                        "error.keycloak.user_creation_failed",
                        new Object[]{status},
                        "Keycloak user creation failed with status: " + status);
            }

            createdUserId = extractCreatedUserId(response, email);
            try {
                addClientRole(createdUserId, role);
            } catch (RuntimeException roleEx) {
                cleanupCreatedUser(createdUserId);
                if (roleEx instanceof ExternalServiceException) {
                    throw roleEx;
                }
                throw new ExternalServiceException(
                        "Keycloak client role assignment failed: " + roleEx.getMessage(),
                        roleEx);
            }
            return createdUserId;
        } catch (RuntimeException ex) {
            if (ex instanceof ExternalServiceException || ex instanceof ConflictException) {
                throw ex;
            }
            cleanupCreatedUser(createdUserId);
            throw ex;
        }
    }

    /**
     * Deletes an existing user from the Keycloak system by the given ID.
     *
     * @param keycloakUserId the unique ID of the user stored in Keycloak
     */
    @Override
    public void deleteUser(String keycloakUserId) {
        // The admin client does not throw on an error status: it returns the response. Unchecked, a refused
        // delete looked like a success, and the "deleted" user could log in again (and be recreated locally).
        Response response;
        try {
            response = keycloak.realm(realm).users().delete(keycloakUserId);
        } catch (RuntimeException ex) {
            throw new ExternalServiceException("error.user.keycloak_delete_failed", new Object[0],
                    "The user could not be deleted from Keycloak.", ex);
        }
        try {
            int status = response.getStatus();
            if (status == Response.Status.NOT_FOUND.getStatusCode()) {
                // Already gone, e.g. a retry after a delete whose local commit failed.
                log.info("Keycloak user {} was already deleted", keycloakUserId);
                return;
            }
            if (status >= 300) {
                throw new ExternalServiceException("error.user.keycloak_delete_failed", new Object[0],
                        "The user could not be deleted from Keycloak (HTTP " + status + ").");
            }
        } finally {
            response.close();
        }
        log.debug("Deleted Keycloak user with ID: {}", keycloakUserId);
    }

    @Override
    public boolean existsUser(String keycloakUserId) {
        try {
            UserRepresentation user = keycloak.realm(realm).users().get(keycloakUserId).toRepresentation();
            return user != null;
        } catch (NotFoundException ex) {
            return false;
        } catch (WebApplicationException ex) {
            if (ex.getResponse() != null && ex.getResponse().getStatus() == Response.Status.NOT_FOUND.getStatusCode()) {
                return false;
            }
            log.warn("Failed to check Keycloak user {}", keycloakUserId, ex);
            return false;
        } catch (RuntimeException ex) {
            log.warn("Failed to check Keycloak user {}", keycloakUserId, ex);
            return false;
        }
    }

    @Override
    public void requirePasswordChange(String keycloakUserId) {
        var resource = keycloak.realm(realm).users().get(keycloakUserId);
        UserRepresentation user = resource.toRepresentation();
        user.setRequiredActions(List.of("UPDATE_PASSWORD"));
        resource.update(user);
        log.debug("Required a password change for Keycloak user with ID: {}", keycloakUserId);
    }

    /**
     * Updates certain data of a user found in the Keycloak system.
     *
     * @param keycloakUserId the ID of the Keycloak user
     * @param firstName the new first name of the user
     * @param lastName the new last name of the user
     */
    @Override
    public void updateUser(String keycloakUserId, String firstName, String lastName) {
        try {
            UserRepresentation user = keycloak.realm(realm).users().get(keycloakUserId).toRepresentation();
            if (firstName != null) user.setFirstName(firstName);
            if (lastName != null) user.setLastName(lastName);
            keycloak.realm(realm).users().get(keycloakUserId).update(user);
            log.debug("Updated Keycloak user with ID: {}", keycloakUserId);
        } catch (Exception ex) {
            log.error("Failed to update user {} in Keycloak", keycloakUserId, ex);
            throw new ExternalServiceException(
                    "error.keycloak.user_update_failed",
                    new Object[]{keycloakUserId},
                    "Keycloak user update failed: " + ex.getMessage());
        }
    }

    /**
     * Extracts the Keycloak ID of the newly created user from the HTTP response
     * received after a successful creation (based on the Location header).
     *
     * @param response the HTTP response returned by the Keycloak admin client
     * @param email the e-mail address of the user, with which we can log the error in case of a failure
     * @return the unique ID (UUID) generated by Keycloak for the created user
     * @throws ExternalServiceException if the created ID is missing from the response
     */
    private String extractCreatedUserId(Response response, String email) {
        String createdUserId = CreatedResponseUtil.getCreatedId(response);
        if (createdUserId == null || createdUserId.isBlank()) {
            throw new ExternalServiceException(
                    "error.keycloak.user_creation_missing_id",
                    new Object[]{email},
                    "Keycloak user creation did not return an id for: " + email);
        }
        log.debug("Extracted created Keycloak user ID: {} for email: {}", createdUserId, email);
        return createdUserId;
    }

    /**
     * Attempts to delete the created user if some error (for example in setting the permissions
     * or a database error) happened in a later phase of the process.
     * Silently swallows the exceptions so as not to hide the original exception – the one that caused the transaction to fail.
     *
     * @param createdUserId the user ID already assigned and created by Keycloak
     */
    private void cleanupCreatedUser(String createdUserId) {
        if (createdUserId == null || createdUserId.isBlank()) {
            return;
        }

        try {
            deleteUser(createdUserId);
        } catch (RuntimeException cleanupEx) {
            // cleanup best-effort: a failed delete must not hide the original error
        }
    }

    /**
     * Assigns a role belonging to a given client (Client Role) to the newly created user
     * in the Keycloak system.
     *
     * @param userId the unique ID of the user in Keycloak
     * @param role the role entity used in our application (UserRole)
     * @throws ExternalServiceException if the referenced client ID cannot be found in Keycloak
     */
    @Override
    public void addClientRole(String userId, UserRole role) {
        assignClientRole(userId, role, true);
    }

    @Override
    public void removeClientRole(String userId, UserRole role) {
        assignClientRole(userId, role, false);
    }

    @Override
    public boolean hasClientRole(String userId, UserRole role) {
        if (userId == null || userId.isBlank() || role == null) {
            return false;
        }
        try {
            ClientRepresentation client = keycloak.realm(realm).clients().findByClientId(clientId).stream()
                    .findFirst()
                    .orElseThrow(() -> new ExternalServiceException(
                            "error.keycloak.client_not_found",
                            new Object[]{clientId},
                            "Keycloak client not found: " + clientId));
            String keycloakRoleName = toKeycloakRoleName(role);
            return keycloak.realm(realm)
                    .users()
                    .get(userId)
                    .roles()
                    .clientLevel(client.getId())
                    .listAll()
                    .stream()
                    .anyMatch(existing -> keycloakRoleName.equals(existing.getName()));
        } catch (jakarta.ws.rs.NotFoundException ex) {
            return false;
        }
    }

    @Override
    public List<String> listUserIdsWithClientRole(UserRole role) {
        if (role == null) {
            return List.of();
        }
        ClientRepresentation client = keycloak.realm(realm).clients().findByClientId(clientId).stream()
                .findFirst()
                .orElseThrow(() -> new ExternalServiceException(
                        "error.keycloak.client_not_found",
                        new Object[]{clientId},
                        "Keycloak client not found: " + clientId));
        var roleMembers = keycloak.realm(realm)
                .clients()
                .get(client.getId())
                .roles()
                .get(toKeycloakRoleName(role));
        List<String> ids = new ArrayList<>();
        int first = 0;
        final int pageSize = 100;
        while (true) {
            List<UserRepresentation> page = roleMembers.getUserMembers(first, pageSize);
            if (page == null || page.isEmpty()) {
                break;
            }
            for (UserRepresentation member : page) {
                if (member != null && member.getId() != null && !member.getId().isBlank()) {
                    ids.add(member.getId());
                }
            }
            if (page.size() < pageSize) {
                break;
            }
            first += pageSize;
        }
        return ids;
    }

    @Override
    public java.util.Optional<String> findUserIdByEmail(String email) {
        if (email == null || email.isBlank()) {
            return java.util.Optional.empty();
        }
        return keycloak.realm(realm).users().searchByEmail(email.trim(), true).stream()
                .map(UserRepresentation::getId)
                .filter(id -> id != null && !id.isBlank())
                .findFirst();
    }

    private void assignClientRole(String userId, UserRole role, boolean grant) {
        ClientRepresentation client = keycloak.realm(realm).clients().findByClientId(clientId).stream()
                .findFirst()
            .orElseThrow(() -> new ExternalServiceException(
                "error.keycloak.client_not_found",
                new Object[]{clientId},
                "Keycloak client not found: " + clientId));

        String keycloakRoleName = toKeycloakRoleName(role);
        var clientRoles = keycloak.realm(realm)
                .users()
                .get(userId)
                .roles()
                .clientLevel(client.getId());
        boolean assigned = clientRoles.listAll().stream()
                .anyMatch(existing -> keycloakRoleName.equals(existing.getName()));
        if (grant == assigned) {
            return;
        }

        RoleRepresentation roleRepresentation = keycloak.realm(realm)
                .clients()
                .get(client.getId())
                .roles()
                .get(keycloakRoleName)
                .toRepresentation();
        if (grant) {
            clientRoles.add(List.of(roleRepresentation));
            log.debug("Assigned client role {} to user ID {} in realm {}", keycloakRoleName, userId, realm);
        } else {
            clientRoles.remove(List.of(roleRepresentation));
            log.debug("Removed client role {} from user ID {} in realm {}", keycloakRoleName, userId, realm);
        }
    }

    /**
     * Performs the mapping between the internal UserRole enumeration of the application and the
     * textual role name expected by Keycloak.
     *
     * @param role the value of the internal role enum
     * @return the role in the textual format defined in Keycloak
     */
    private String toKeycloakRoleName(UserRole role) {
        return switch (role) {
            case COACH -> "coach";
            case PLAYER -> "player";
            case FAN -> "fan";
            case PARENT -> "parent";
            case CLUB_ADMIN -> "club_admin";
            case ADMIN -> "admin";
        };
    }
}