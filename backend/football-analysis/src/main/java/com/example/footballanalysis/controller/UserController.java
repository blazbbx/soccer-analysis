package com.example.footballanalysis.controller;

import com.example.footballanalysis.model.requests.CreateUserRequest;
import com.example.footballanalysis.model.requests.UpdateUserRequest;
import com.example.footballanalysis.model.requests.RegisterUserRequest;
import com.example.footballanalysis.model.responses.UserPageResponse;
import com.example.footballanalysis.model.responses.UserResponse;
import com.example.footballanalysis.service.UserRegistrationService;
import com.example.footballanalysis.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final UserRegistrationService userRegistrationService;

    /**
     * Returns all users in the system.
     *
     * @return list of users.
     */
    @GetMapping
    public ResponseEntity<UserPageResponse> getAllUsers(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "q", required = false) String query) {
        return ResponseEntity.ok(userService.getAllUsers(page, size, query));
    }

    /**
     * Gets the data of a given user by ID.
     *
     * @param id the unique ID of the user (UUID).
     * @return the data of the fetched user.
     */
    @GetMapping("/{id}")
    public ResponseEntity<UserResponse> getUser(@PathVariable UUID id) {
        return ResponseEntity.ok(userService.getUser(id));
    }

    /**
     * Creates a new user in the system as an administrator.
     * <p>
     * Expected payload body: { "email": "...", "firstName": "...", "lastName": "...", "password": "...", "role": "PLAYER" }
     *
     * @param req the request containing the data of the user to be created.
     * @param jwt the JWT of the authenticated user.
     * @return the data of the successfully created user.
     */
    @PostMapping
    public ResponseEntity<UserResponse> createUser(@AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody CreateUserRequest req) {
        return ResponseEntity.ok(userService.createUser(req, jwt));
    }

    /**
     * Finalizes the registration of a user using an invitation token (invite token).
     *
     * @param req the request containing the registration data and the token.
     * @return the data of the successfully registered user (201 Created).
     */
    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterUserRequest req) {
        return ResponseEntity.status(201).body(userRegistrationService.registerWithInvite(req));
    }

    @PutMapping("/{id}")
    public ResponseEntity<UserResponse> updateUser(@PathVariable UUID id,
                                                   @AuthenticationPrincipal Jwt jwt,
                                                   @RequestBody UpdateUserRequest req) {
        return ResponseEntity.ok(userService.updateUser(id, req, jwt));
    }

    /**
     * Updates the own profile of the signed-in user.
     *
     * @param jwt the JWT of the authenticated user.
     * @param req the data to be changed.
     * @return the data of the updated user.
     */
    @PutMapping("/me")
    public ResponseEntity<UserResponse> updateMyProfile(@AuthenticationPrincipal Jwt jwt, @RequestBody UpdateUserRequest req) {
        return ResponseEntity.ok(userService.updateMyUser(req, jwt));
    }

    /**
     * Deletes a user from the system.
     *
     * @param id the unique ID of the user to be deleted (UUID).
     * @param jwt the JWT of the authenticated user.
     * @return contains no content (204 No Content).
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        userService.deleteUser(id, jwt);
        return ResponseEntity.noContent().build();
    }
}
