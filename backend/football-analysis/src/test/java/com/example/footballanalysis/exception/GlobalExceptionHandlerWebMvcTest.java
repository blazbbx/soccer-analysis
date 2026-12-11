package com.example.footballanalysis.exception;

import com.example.footballanalysis.controller.MatchController;
import com.example.footballanalysis.controller.TeamController;
import com.example.footballanalysis.controller.UserController;
import com.example.footballanalysis.service.ClipService;
import com.example.footballanalysis.service.MatchService;
import com.example.footballanalysis.service.UserRegistrationService;
import com.example.footballanalysis.service.TeamService;
import com.example.footballanalysis.service.UserService;
import com.example.footballanalysis.model.requests.UploadMatchRequest;
import com.example.footballanalysis.model.db.user.User;
import com.example.footballanalysis.model.db.user.UserRole;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.FixedLocaleResolver;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Locale;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for the HTTP-level behaviour of the GlobalExceptionHandler.
 *
 * ─── WHAT IS AN INTEGRATION TEST (@WebMvcTest)? ──────────────────────────────
 * @WebMvcTest starts a "quasi-real" Spring MVC environment:
 *  - It loads the given Controller classes (e.g. UserController, TeamController)
 *  - It loads the @RestControllerAdvice error handlers (GlobalExceptionHandler)
 *  - It does NOT start a database, does NOT load @Service beans
 *    → we replace these with Mockito mocks defined by hand in MockConfig
 *
 * This test differs from the unit test (GlobalExceptionHandlerUnitTest) in that
 * here we work with MockMvc, which simulates a real HTTP request/response cycle.
 * Jackson JSON deserialization, @Valid validation and URL routing are all "live":
 * we see exactly what a real client would get.
 *
 * ─── RFC 7807 ProblemDetail – the standard JSON structure of the error response ────
 *
 *   {
 *     "type":      "about:blank",
 *     "status":    404,                       ← HTTP status code (int)
 *     "title":     "Resource Not Found",      ← short, machine-oriented text
 *     "detail":    "User not found: ...",     ← human-readable message
 *     "traceId":   "a1b2c3d4-...",            ← makes it searchable in the log
 *     "timestamp": "2026-03-16T12:34:56Z",    ← time of the error
 *     "errors":    { "field": ["message"] }   ← only for validation/FieldConflict errors
 *   }
 *
 * About the JsonPath syntax ($.field, $.errors.email[*]):
 *  - $  → the root of the JSON
 *  - $.status → the "status" field
 *  - $.errors.email[*] → all elements of the "email" list of the "errors" object
 */
@WebMvcTest(controllers = {UserController.class, MatchController.class, TeamController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, GlobalExceptionHandlerWebMvcTest.MockConfig.class})
class GlobalExceptionHandlerWebMvcTest {

    /**
     * Mock configuration: since @WebMvcTest does not load @Service beans,
     * we provide them by hand as Mockito mocks.
     * With the given().willThrow() / willThrow().given() calls we tell
     * what the mock should "do" in the given test.
     */
    @TestConfiguration
    static class MockConfig {
        @Bean UserService userService()   { return Mockito.mock(UserService.class); }
        @Bean MatchService matchService() { return Mockito.mock(MatchService.class); }
        @Bean ClipService clipService()   { return Mockito.mock(ClipService.class); }
        @Bean TeamService teamService()   { return Mockito.mock(TeamService.class); }
        @Bean UserRegistrationService userRegistrationService() { return Mockito.mock(UserRegistrationService.class); }
        @Bean com.example.footballanalysis.service.UserAccessService userAccessService() {
            return Mockito.mock(com.example.footballanalysis.service.UserAccessService.class);
        }
        @Bean com.example.footballanalysis.service.MatchMediaUrls matchMediaUrls() {
            return Mockito.mock(com.example.footballanalysis.service.MatchMediaUrls.class);
        }
        @Bean com.example.footballanalysis.service.MatchIngestionOrchestrator matchIngestionOrchestrator() {
            return Mockito.mock(com.example.footballanalysis.service.MatchIngestionOrchestrator.class);
        }

        /**
         * The tests should always get an ENGLISH locale.
         * Note: in @WebMvcTest the AcceptHeaderLocaleResolver may also be active,
         * so the @BeforeAll Locale.setDefault() is also necessary (because of Hibernate Validator).
         */
        @Bean
        LocaleResolver localeResolver() {
            return new FixedLocaleResolver(Locale.ENGLISH);
        }
    }

    /**
     * The message interpolator of Hibernate Validator uses Locale.getDefault()
     * if no Spring LocaleContextMessageInterpolator is wired in.
     * This means that FieldError.getDefaultMessage() would be interpolated with the default locale of the JVM
     * (typically hu_HU on a developer machine).
     * For the determinism of all tests we set it to ENGLISH.
     */
    @BeforeAll
    static void forceEnglishLocale() {
        Locale.setDefault(Locale.ENGLISH);
    }

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired MatchService matchService;
    @Autowired ClipService clipService;
    @Autowired TeamService teamService;
    @Autowired UserRegistrationService userRegistrationService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(userService, matchService, clipService, teamService, userRegistrationService);
    }

    // =========================================================================
    // USER – NotFoundException (404)
    // =========================================================================

    @Nested
    @DisplayName("User – NotFoundException (404)")
    class UserNotFoundTests {

        @Test
        @DisplayName("GET /api/users/{id} nem létező ID → 404, helyes ProblemDetail mezők + traceId")
        void getUser_notFound_returns404WithProblemDetail() throws Exception {
            UUID missingId = UUID.randomUUID();
            given(userService.getUser(missingId))
                    .willThrow(new NotFoundException("User not found: " + missingId));

            mockMvc.perform(get("/api/users/{id}", missingId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"))
                    .andExpect(jsonPath("$.detail").value("User not found: " + missingId))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.timestamp").exists())
                    // NotFoundException has no "errors" field – it exists only for validation errors
                    .andExpect(jsonPath("$.errors").doesNotExist());
        }

        @Test
        @DisplayName("DELETE /api/users/{id} nem létező ID → 404")
        void deleteUser_notFound_returns404() throws Exception {
            UUID missingId = UUID.randomUUID();
            // For methods with a void return type the willThrow().given() syntax has to be used
            // (not given().willThrow(), because void has no return value)
            willThrow(new NotFoundException("User not found: " + missingId))
                    .given(userService).deleteUser(eq(missingId), nullable(org.springframework.security.oauth2.jwt.Jwt.class));

            mockMvc.perform(delete("/api/users/{id}", missingId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"))
                    .andExpect(jsonPath("$.detail").value("User not found: " + missingId))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }
    }

    // =========================================================================
    // USER – @Valid validation errors (400)
    //
    // The @Valid annotation is on the POST method of the UserController:
    //   public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateUserRequest req)
    //
    // If any @NotBlank / @Email / @Size constraint fails,
    // Spring automatically throws a MethodArgumentNotValidException.
    // The handler catches it and returns it grouped by field name.
    // =========================================================================

    @Nested
    @DisplayName("User – @Valid validációs hibák (400)")
    class UserValidationTests {

        @Test
        @DisplayName("POST /api/users minden mező üres → 400, minden megsértett mező az errors-ban")
        void createUser_allFieldsEmpty_returns400WithAllFieldErrors() throws Exception {
            String body = """
                    {
                      "email":     "",
                      "firstName": "",
                      "lastName":  "",
                      "password":  "",
                      "role":      "X"
                    }
                    """;

            mockMvc.perform(post("/api/users")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Validation Failed"))
                    .andExpect(jsonPath("$.detail").value("Validation failed"))
                    .andExpect(jsonPath("$.errors.email[*]",    hasItem("Email is required.")))
                    .andExpect(jsonPath("$.errors.email[*]",    hasItem("Please provide a valid email address.")))
                    .andExpect(jsonPath("$.errors.firstName[*]", hasItem("First name is required.")))
                    .andExpect(jsonPath("$.errors.firstName[*]", hasItem("First name must be between 2 and 100 characters long.")))
                    .andExpect(jsonPath("$.errors.lastName[*]",  hasItem("Last name is required.")))
                    .andExpect(jsonPath("$.errors.lastName[*]",  hasItem("Last name must be between 2 and 100 characters long.")))
                    .andExpect(jsonPath("$.errors.password[*]",  hasItem("Password is required.")))
                    .andExpect(jsonPath("$.errors.password[*]",  hasItem("Password must be between 10 and 72 characters long.")))
                    .andExpect(jsonPath("$.errors.role[*]",      hasItem("Role must be one of ADMIN, PLAYER, COACH, or FAN.")));
        }

        @Test
        @DisplayName("POST /api/users érvénytelen email formátum → 400, errors.email")
        void createUser_invalidEmailFormat_returns400WithEmailError() throws Exception {
            String body = """
                    {
                      "email":     "not-an-email",
                      "firstName": "John",
                      "lastName":  "Doe",
                      "password":  "secret-pass-123",
                      "role":      "PLAYER"
                    }
                    """;

            mockMvc.perform(post("/api/users")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.email[*]",
                            hasItem("Please provide a valid email address.")));
        }
    }

    // =========================================================================
    // USER – FieldConflictException (409 – with an errors map)
    //
    // The FieldConflictException is thrown when a business rule is violated,
    // and we want to know in WHICH field the problem is.
    // It gives the same $.errors.{field} structure as @Valid → the frontend handles it uniformly.
    // =========================================================================

    @Nested
    @DisplayName("User – FieldConflictException (409 – errors map-pel, mint @Valid)")
    class UserConflictTests {

        @Test
        @DisplayName("POST /api/users foglalt email → 409, errors.email tartalmazza az üzenetet")
        void createUser_emailAlreadyInUse_returns409WithFieldErrors() throws Exception {
            String body = """
                    {
                      "email":     "test@example.com",
                      "firstName": "John",
                      "lastName":  "Doe",
                      "password":  "secret-pass-123",
                      "role":      "PLAYER"
                    }
                    """;
            given(userService.createUser(any(), nullable(org.springframework.security.oauth2.jwt.Jwt.class))).willThrow(
                    new FieldConflictException("email",
                            "error.user.email.conflict", new Object[]{"test@example.com"},
                            "Email already in use: test@example.com"));

            mockMvc.perform(post("/api/users")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.title").value("Resource Conflict"))
                    .andExpect(jsonPath("$.detail").value("Email already in use: test@example.com"))
                    .andExpect(jsonPath("$.errors.email[*]", hasItem("Email already in use: test@example.com")))
                    .andExpect(jsonPath("$.timestamp").exists());
        }
    }

    // =========================================================================
    // USER REGISTER – validation and business-rule errors
    // =========================================================================

    @Nested
    @DisplayName("User register – validáció és business-rule hibák")
    class UserRegisterTests {

        @Test
        @DisplayName("POST /api/users/register üres inviteToken → 400, errors.inviteToken")
        void register_blankInviteToken_returns400ValidationError() throws Exception {
            String body = """
                    {
                      "email": "player@test.com",
                      "firstName": "Peter",
                      "lastName": "Parker",
                      "password": "secret-pass-123",
                      "inviteToken": ""
                    }
                    """;

            mockMvc.perform(post("/api/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Validation Failed"))
                    .andExpect(jsonPath("$.detail").value("Validation failed"))
                    .andExpect(jsonPath("$.errors.inviteToken[*]", hasItem("Invite token is required.")));
        }

        @Test
        @DisplayName("POST /api/users/register ismeretlen invite token → 404")
        void register_inviteNotFound_returns404() throws Exception {
            String body = """
                    {
                      "email": "player@test.com",
                      "firstName": "Peter",
                      "lastName": "Parker",
                      "password": "secret-pass-123",
                      "inviteToken": "missing-token"
                    }
                    """;

            given(userRegistrationService.registerWithInvite(any()))
                    .willThrow(new NotFoundException("Invite not found: missing-token"));

            mockMvc.perform(post("/api/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"))
                    .andExpect(jsonPath("$.detail").value("Invite not found: missing-token"))
                    .andExpect(jsonPath("$.errors").doesNotExist());
        }

        @Test
        @DisplayName("POST /api/users/register lejárt invite → 400")
        void register_expiredInvite_returns400() throws Exception {
            String body = """
                    {
                      "email": "player@test.com",
                      "firstName": "Peter",
                      "lastName": "Parker",
                      "password": "secret-pass-123",
                      "inviteToken": "expired-token"
                    }
                    """;

            given(userRegistrationService.registerWithInvite(any()))
                    .willThrow(new BadRequestException("This invite link has expired."));

            mockMvc.perform(post("/api/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.detail").value("This invite link has expired."));
        }

        @Test
        @DisplayName("POST /api/users/register elfogyott invite → 400")
        void register_exhaustedInvite_returns400() throws Exception {
            String body = """
                    {
                      "email": "player@test.com",
                      "firstName": "Peter",
                      "lastName": "Parker",
                      "password": "secret-pass-123",
                      "inviteToken": "exhausted-token"
                    }
                    """;

            given(userRegistrationService.registerWithInvite(any()))
                    .willThrow(new BadRequestException("This invite link has already been used."));

            mockMvc.perform(post("/api/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.detail").value("This invite link has already been used."));
        }

        @Test
        @DisplayName("POST /api/users/register foglalt email → 409, errors.email")
        void register_emailAlreadyInUse_returns409WithFieldErrors() throws Exception {
            String body = """
                    {
                      "email": "player@test.com",
                      "firstName": "Peter",
                      "lastName": "Parker",
                      "password": "secret-pass-123",
                      "inviteToken": "invite-token"
                    }
                    """;

            given(userRegistrationService.registerWithInvite(any())).willThrow(
                    new FieldConflictException("email",
                            "error.user.email.conflict", new Object[]{"player@test.com"},
                            "Email already in use: player@test.com"));

            mockMvc.perform(post("/api/users/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.title").value("Resource Conflict"))
                    .andExpect(jsonPath("$.detail").value("Email already in use: player@test.com"))
                    .andExpect(jsonPath("$.errors.email[*]", hasItem("Email already in use: player@test.com")))
                    .andExpect(jsonPath("$.timestamp").exists());
        }
    }

    // =========================================================================
    // TEAM – NotFoundException, validation, ConflictException
    //
    // Through the TeamController we demonstrate that:
    //  - NotFoundException → 404 (no errors field)
    //  - @Valid validation → 400 (there is an errors field)
    //  - ConflictException → 409 (NO errors field – it exists only for FieldConflictException)
    // =========================================================================

    @Nested
    @DisplayName("Team – NotFoundException, @Valid validáció, ConflictException")
    class TeamTests {

        @Test
        @DisplayName("GET /api/teams/{id} nem létező csapat → 404, nincs errors mező")
        void getTeam_notFound_returns404WithoutErrorsMap() throws Exception {
            UUID teamId = UUID.randomUUID();
            given(teamService.getTeam(eq(teamId), nullable(User.class)))
                    .willThrow(new NotFoundException("Team not found: " + teamId));

            mockMvc.perform(get("/api/teams/{id}", teamId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"))
                    .andExpect(jsonPath("$.detail").value("Team not found: " + teamId))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.errors").doesNotExist());
        }

        @Test
        @DisplayName("POST /api/teams üres névvel → 400, errors.name tartalmaz üzenetet")
        void createTeam_blankName_returns400ValidationError() throws Exception {
            String body = """
                    {
                      "name": ""
                    }
                    """;

            mockMvc.perform(post("/api/teams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Validation Failed"))
                    .andExpect(jsonPath("$.errors.name[*]", hasItem("Team name is required.")));
        }

        @Test
        @DisplayName("POST /api/teams 100+ karakteres névvel → 400, errors.name max hossz üzenet")
        void createTeam_nameTooLong_returns400WithSizeError() throws Exception {
            String body = String.format("""
                    {
                      "name": "%s"
                    }
                    """, "A".repeat(101));

            mockMvc.perform(post("/api/teams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.name[*]",
                            hasItem("Team name must be at most 100 characters long.")));
        }

        @Test
        @DisplayName("POST /api/teams duplikált névvel → 409 ConflictException, NINCS errors mező")
        void createTeam_duplicateName_returns409WithoutErrorsMap() throws Exception {
            // The difference between ConflictException and FieldConflictException:
            //  - ConflictException: the problem concerns the whole resource → NO errors field
            //  - FieldConflictException: exactly one field causes it → there IS an errors.{field} field
            String body = """
                    {
                      "name":      "Team1",
                      "shortName": "TM1"
                    }
                    """;
            given(teamService.createTeam(any(), nullable(org.springframework.security.oauth2.jwt.Jwt.class))).willThrow(
                    new ConflictException("A team with this name already exists: Team1"));

            mockMvc.perform(post("/api/teams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.title").value("Resource Conflict"))
                    .andExpect(jsonPath("$.detail").value("A team with this name already exists: Team1"))
                    .andExpect(jsonPath("$.errors").doesNotExist())
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("DELETE /api/teams/{id} nem létező csapat → 404")
        void deleteTeam_notFound_returns404() throws Exception {
            UUID teamId = UUID.randomUUID();
            willThrow(new NotFoundException("Team not found: " + teamId))
                    .given(teamService).deleteTeam(eq(teamId), any());

            mockMvc.perform(delete("/api/teams/{id}", teamId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"));
        }

        @Test
        @DisplayName("PUT /api/teams/{id} üres névvel → 400 validációs hiba")
        void updateTeam_blankName_returns400() throws Exception {
            UUID teamId = UUID.randomUUID();
            String body = """
                    {
                      "name": ""
                    }
                    """;

            mockMvc.perform(put("/api/teams/{id}", teamId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.name[*]", hasItem("Team name is required.")));
        }
    }

    // =========================================================================
    // TEAM – /me route auth / role / identity errors
    // =========================================================================

    @Nested
    @DisplayName("Team – /me auth / role / identity hibák")
    class TeamMyTeamsTests {

        @Test
        @DisplayName("GET /api/teams/me auth nélkül → 401 Unauthorized")
        void getMyTeams_withoutAuthentication_returns401() throws Exception {
            given(teamService.getMyTeams(null, UserRole.COACH))
                    .willThrow(new UnauthorizedException("Authentication is required to access this resource."));

            mockMvc.perform(get("/api/teams/me").param("view", "COACH"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.title").value("Unauthorized"))
                    .andExpect(jsonPath("$.detail").value("Authentication is required to access this resource."));
        }

        @Test
        @DisplayName("GET /api/teams/me támogatott szerepkör nélkül → 400")
        void getMyTeams_withoutSupportedRole_returns400() throws Exception {
            given(teamService.getMyTeams(any(), eq(UserRole.COACH)))
                    .willThrow(new BadRequestException("Authenticated token does not contain a supported role."));

            mockMvc.perform(get("/api/teams/me").param("view", "COACH").with(jwt()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.detail").value("Authenticated token does not contain a supported role."));
        }

        @Test
        @DisplayName("GET /api/teams/me ismert szerepkörrel, de nincs hozzá rendelt user → 404")
        void getMyTeams_userNotFound_returns404() throws Exception {
            given(teamService.getMyTeams(any(), eq(UserRole.COACH)))
                    .willThrow(new NotFoundException("Coach not found for authenticated user: coach@test.com"));

            mockMvc.perform(get("/api/teams/me").param("view", "COACH").with(jwt()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"))
                    .andExpect(jsonPath("$.detail").value("Coach not found for authenticated user: coach@test.com"));
        }
    }

    // =========================================================================
    // MATCH – ExternalServiceException (503) and WebhookPayloadException (400)
    // =========================================================================

    @Nested
    @DisplayName("Match – ExternalServiceException (503) és WebhookPayloadException (400)")
    class MatchExternalErrorTests {

        @Test
        @DisplayName("POST /api/matches/upload → S3/MinIO elérhetetlenség → 503 Service Unavailable")
        void initiateUpload_externalServiceError_returns503() throws Exception {
            String body = """
                    {
                      "originalFilename": "match.mp4",
                      "homeTeamColor": "Premier",
                      "awayTeamColor": "Premier",
                      "refereeColor": "Elite",
                      "fileSize": 1000000,
                      "pitchType": "FOOTBALL",
                      "venueType": "OUTDOOR"
                    }
                    """;
            given(matchService.initiateMatchUpload(any(UploadMatchRequest.class), nullable(User.class)))
                    .willThrow(new ExternalServiceException("S3 service unavailable"));

            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.title").value("External Service Error"))
                    .andExpect(jsonPath("$.detail").value("S3 service unavailable"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("POST /api/matches/upload → hibás webhook payload → 400 Webhook Error")
        void initiateUpload_webhookPayloadError_returns400() throws Exception {
            String body = """
                    {
                      "originalFilename": "match.mp4",
                      "homeTeamColor": "Premier",
                      "awayTeamColor": "Premier",
                      "refereeColor": "Elite",
                      "fileSize": 1000000,
                      "pitchType": "FOOTBALL",
                      "venueType": "OUTDOOR"
                    }
                    """;
            given(matchService.initiateMatchUpload(any(UploadMatchRequest.class), nullable(User.class)))
                    .willThrow(new WebhookPayloadException("Missing required field 'matchId'"));

            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Webhook Error"))
                    .andExpect(jsonPath("$.detail").value("Missing required field 'matchId'"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("GET /api/matches/{id} nem létező mérkőzés → 404")
        void getMatch_notFound_returns404() throws Exception {
            UUID matchId = UUID.randomUUID();
            given(matchService.getMatchDetails(eq(matchId), nullable(User.class)))
                    .willThrow(new NotFoundException("Match not found: " + matchId));

            mockMvc.perform(get("/api/matches/{id}", matchId))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.title").value("Resource Not Found"));
        }
    }

    // =========================================================================
    // Generic Exception → 500 (internal details hidden, security guarantee)
    //
    // This handler catches all unexpected exceptions.
    // The most important security guarantee: the stack trace, the class names and the internal
    // messages NEVER get out to the client – only a generic text.
    // =========================================================================

    @Nested
    @DisplayName("Generikus Exception → 500 (belső részletek elrejtve)")
    class GenericExceptionTests {

        @Test
        @DisplayName("NullPointerException a service-ben → 500, belső üzenet NEM látható a kliensnek")
        void nullPointerException_returns500_withGenericDetail() throws Exception {
            given(userService.getAllUsers(nullable(Integer.class), nullable(Integer.class), nullable(String.class)))
                    .willThrow(new NullPointerException("null at UserRepository.java:42 – INTERNAL"));

            mockMvc.perform(get("/api/users"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.status").value(500))
                    .andExpect(jsonPath("$.title").value("Internal Server Error"))
                    // "INTERNAL", "UserRepository" etc. must NOT appear to the client:
                    .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("Bármilyen váratlan hiba → traceId és timestamp van a válaszban")
        void anyUnexpectedError_traceIdAndTimestampPresent() throws Exception {
            given(userService.getAllUsers(nullable(Integer.class), nullable(Integer.class), nullable(String.class)))
                    .willThrow(new IllegalStateException("internal state corrupt"));

            mockMvc.perform(get("/api/users"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.timestamp").exists());
        }
    }

    // =========================================================================
    // Malformed HTTP requests – Spring MVC internal errors
    //
    // These are handled by Spring's ResponseEntityExceptionHandler (which we inherit),
    // but the createProblemDetail() override makes sure that the traceId
    // and the timestamp end up in them too.
    // =========================================================================

    @Nested
    @DisplayName("Rosszul formázott kérések – Spring MVC belső hibák (400)")
    class MalformedRequestTests {

        @Test
        @DisplayName("Rosszul formált JSON body → 400 Bad Request")
        void malformedJson_returns400() throws Exception {
            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.detail").exists())
                    .andExpect(jsonPath("$.timestamp").exists())
                    .andExpect(jsonPath("$.errors").doesNotExist());
        }

        @Test
        @DisplayName("POST /api/matches/upload üres originalFilename → 400, errors.originalFilename")
        void blankOriginalFilename_returns400WithValidationError() throws Exception {
            String body = """
                    {
                      "originalFilename": ""
                    }
                    """;

            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Validation failed"))
                    .andExpect(jsonPath("$.errors.originalFilename[*]",
                            hasItem("Original filename is required.")));
        }

        @Test
        @DisplayName("GET /api/users/{id} UUID-nak nem megfelelő path → 400 Type Mismatch, pontos detail")
        void invalidUuidPathVariable_returns400TypeMismatch() throws Exception {
            mockMvc.perform(get("/api/users/{id}", "not-a-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Type Mismatch"))
                    .andExpect(jsonPath("$.detail").value("Invalid format for parameter 'id': 'not-a-uuid'."))
                    .andExpect(jsonPath("$.timestamp").exists())
                    .andExpect(jsonPath("$.errors").doesNotExist());
        }

        @Test
        @DisplayName("UUID mezőbe nem-UUID string a body-ban → 400 Bad Request (Jackson parse hiba)")
        void invalidUuidInRequestBody_returns400() throws Exception {
            // Jackson cannot convert the "not-a-uuid" string to a UUID →
            // HttpMessageNotReadableException → it is caught by the default handler of Spring
            String body = """
                    {
                      "originalFilename": "match.mp4",
                      "homeTeamId": "not-a-uuid"
                    }
                    """;

            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.timestamp").exists());
        }
    }

    // =========================================================================
    // TraceID and timestamp – they must be present for every HTTP error type
    //
    // This is a "cross-cutting concern" test: we do not test one specific exception type,
    // but whether the traceId passes through EVERY error code.
    // This matters because the traceId is the only link between the error seen by the client
    // and the detailed stack trace in the server log.
    // =========================================================================

    @Nested
    @DisplayName("TraceID és timestamp – minden hibatípusnál jelen vannak")
    class TraceIdPresenceTests {

        @Test
        @DisplayName("404-es válaszban traceId és timestamp jelen vannak")
        void notFoundResponse_hasTraceIdAndTimestamp() throws Exception {
            UUID id = UUID.randomUUID();
            given(userService.getUser(id)).willThrow(new NotFoundException("not found"));

            mockMvc.perform(get("/api/users/{id}", id))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.timestamp").exists());
        }

        @Test
        @DisplayName("409-es ConflictException válaszban is van traceId")
        void conflictResponse_hasTraceId() throws Exception {
            String body = """
                    {
                      "name": "Arsenal"
                    }
                    """;
            given(teamService.createTeam(any(), nullable(org.springframework.security.oauth2.jwt.Jwt.class)))
                    .willThrow(new ConflictException("already exists"));

            mockMvc.perform(post("/api/teams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("503-as ExternalServiceException válaszban is van traceId")
        void serviceUnavailableResponse_hasTraceId() throws Exception {
            String body = """
                    {
                      "originalFilename": "match.mp4"
                    }
                    """;
            given(matchService.initiateMatchUpload(any(UploadMatchRequest.class), nullable(User.class)))
                    .willThrow(new ExternalServiceException("service down"));

            mockMvc.perform(post("/api/matches/upload")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(jsonPath("$.traceId").isNotEmpty());
        }

        @Test
        @DisplayName("500-as Internal Server Error válaszban is van traceId – logból megtalálható")
        void internalServerErrorResponse_hasTraceId() throws Exception {
            given(userService.getAllUsers(nullable(Integer.class), nullable(Integer.class), nullable(String.class)))
                    .willThrow(new RuntimeException("crash"));

            mockMvc.perform(get("/api/users"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.timestamp").exists());
        }
    }
}
