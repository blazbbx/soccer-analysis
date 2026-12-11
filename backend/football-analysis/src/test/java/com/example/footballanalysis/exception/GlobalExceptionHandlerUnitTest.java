package com.example.footballanalysis.exception;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the GlobalExceptionHandler class.
 *
 * ─── WHAT IS A UNIT TEST? ───────────────────────────────────────────────────
 * A unit test calls the methods of the class under test DIRECTLY,
 * without starting Spring MVC, the HTTP layer or a database.
 *
 * Advantages:
 *  - Very fast to run (milliseconds, not seconds)
 *  - Exceptions that are hard to trigger through HTTP can be tested as well
 *    (e.g. ConstraintViolationException, DataIntegrityViolationException)
 *  - The cause chaining, the exception hierarchy and the classifier logic
 *    (DatabaseErrorClassifier) can be verified easily and precisely
 *
 * ─── HOW DOES IT WORK? ──────────────────────────────────────────────────────
 * 1. @BeforeEach: before every test we create a handler instance
 *    - We build a real GlobalExceptionHandler (not a mock)
 *    - We load the error codes into a StaticMessageSource (instead of messages.properties)
 *    - We set the locale to English (so that the tests are deterministic)
 *
 * 2. The tests call the @ExceptionHandler methods directly
 *    (e.g. handler.handleNotFound(ex)) and check the returned ProblemDetail object
 *    with AssertJ assertThat() calls.
 *
 * 3. We use Mockito.mock() where Java interfaces have to be "played"
 *    (for example the ConstraintViolation and Path interfaces cannot be created with a plain new).
 */
@DisplayName("GlobalExceptionHandler unit tesztek")
class GlobalExceptionHandlerUnitTest {

    /** The handler under test – not a mock, but a real instance. */
    private GlobalExceptionHandler handler;

    /**
     * Initialization that runs before every test.
     * The StaticMessageSource is a simple, in-memory MessageSource implementation –
     * it does not read from a file, we give the key-message pairs directly.
     */
    @BeforeEach
    void setUp() {
        StaticMessageSource messageSource = new StaticMessageSource();
        messageSource.addMessage("error.user.not_found",       Locale.ENGLISH, "User not found: {0}");
        messageSource.addMessage("error.user.email.conflict",  Locale.ENGLISH, "Email already in use: {0}");
        messageSource.addMessage("error.database.unique",      Locale.ENGLISH, "Resource already exists.");
        messageSource.addMessage("error.database.not_null",    Locale.ENGLISH, "Required field is missing.");
        messageSource.addMessage("error.database.foreign_key", Locale.ENGLISH, "Relationship violation.");
        messageSource.addMessage("error.database.constraint",  Locale.ENGLISH, "Database constraint violated.");
        messageSource.addMessage("error.internal_server_error", Locale.ENGLISH, "An unexpected error occurred.");

        // The LocaleContextHolder is a ThreadLocal store – it tells Spring
        // which language to use in the current thread for translating the messages.
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        handler = new GlobalExceptionHandler(messageSource);
    }

    /** After every test it clears the locale and MDC settings so that the tests do not get mixed up. */
    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
        MDC.clear();
    }

    // =========================================================================
    // NotFoundException → HTTP 404
    // =========================================================================

    /**
     * A @Nested class is a logical group – it holds the related tests together.
     * It serves organizational purposes only, it does not change how the tests work.
     */
    @Nested
    @DisplayName("NotFoundException (404)")
    class NotFoundTests {

        @Test
        @DisplayName("Fallback üzenettel → 404 Not Found, helyes title és detail")
        void fallbackMessage_returns404() {
            NotFoundException ex = new NotFoundException("User not found: abc");

            ProblemDetail pd = handler.handleNotFound(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
            assertThat(pd.getTitle()).isEqualTo("Resource Not Found");
            assertThat(pd.getDetail()).isEqualTo("User not found: abc");
        }

        @Test
        @DisplayName("i18n messageCode esetén a MessageSource fordítja le az üzenetet ('{0}' → id értéke)")
        void withMessageCode_returnsLocalizedDetail() {
            UUID id = UUID.randomUUID();
            NotFoundException ex = new NotFoundException(
                    "error.user.not_found", new Object[]{id}, "User not found: " + id);

            ProblemDetail pd = handler.handleNotFound(ex);

            // A StaticMessageSource feloldja: "User not found: {0}" → "User not found: <id>"
            assertThat(pd.getDetail()).isEqualTo("User not found: " + id);
        }

        @Test
        @DisplayName("Nincs 'errors' mező – azt csak FieldConflictException adja")
        void noErrorsProperty_inResponse() {
            ProblemDetail pd = handler.handleNotFound(new NotFoundException("not found"));

            assertThat(pd.getProperties()).doesNotContainKey("errors");
        }
    }

    // =========================================================================
    // ConflictException → HTTP 409 (WITHOUT field-level info)
    // =========================================================================

    @Nested
    @DisplayName("ConflictException (409 – errors mező nélkül)")
    class ConflictTests {

        @Test
        @DisplayName("→ 409 Conflict, helyes title, nincs errors map")
        void returns409WithoutErrorsMap() {
            ConflictException ex =
                    new ConflictException("A team with this name already exists: Arsenal");

            ProblemDetail pd = handler.handleConflict(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(pd.getTitle()).isEqualTo("Resource Conflict");
            assertThat(pd.getDetail()).isEqualTo("A team with this name already exists: Arsenal");
            // Deliberately there is no "errors" – the frontend reads the $.detail
            assertThat(pd.getProperties()).doesNotContainKey("errors");
        }
    }

    // =========================================================================
    // FieldConflictException → HTTP 409 (WITH field-level info)
    // Exactly the same $.errors structure as for the @Valid validation errors –
    // so the frontend can handle both cases uniformly.
    // =========================================================================

    @Nested
    @DisplayName("FieldConflictException (409 – errors.{mező} struktúrával)")
    class FieldConflictTests {

        @Test
        @DisplayName("→ 409, errors.email lista tartalmazza a hibaüzenetet")
        void returns409WithFieldLevelErrorsMap() {
            FieldConflictException ex = new FieldConflictException(
                    "email",
                    "error.user.email.conflict", new Object[]{"test@example.com"},
                    "Email already in use: test@example.com");

            ProblemDetail pd = handler.handleFieldConflict(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(pd.getTitle()).isEqualTo("Resource Conflict");
            assertThat(pd.getDetail()).isEqualTo("Email already in use: test@example.com");

            @SuppressWarnings("unchecked")
            Map<String, List<String>> errors =
                    (Map<String, List<String>>) pd.getProperties().get("errors");
            assertThat(errors).containsKey("email");
            assertThat(errors.get("email")).contains("Email already in use: test@example.com");
        }

        @Test
        @DisplayName("getField() visszaadja, melyik mezőben van az ütközés")
        void getField_returnsStoredFieldName() {
            FieldConflictException ex = new FieldConflictException(
                    "username", null, null, "Username already taken");

            assertThat(ex.getField()).isEqualTo("username");
        }

        @Test
        @DisplayName("FieldConflictException a ConflictException és AppException leszármazottja")
        void isInstanceOfConflictExceptionAndAppException() {
            FieldConflictException ex = new FieldConflictException(
                    "email", null, null, "conflict");

            assertThat(ex).isInstanceOf(ConflictException.class);
            assertThat(ex).isInstanceOf(AppException.class);
            assertThat(ex).isInstanceOf(RuntimeException.class);
        }
    }

    // =========================================================================
    // BadRequestException → HTTP 400
    // =========================================================================

    @Nested
    @DisplayName("BadRequestException (400)")
    class BadRequestTests {

        @Test
        @DisplayName("→ 400 Bad Request, helyes title és detail")
        void returns400() {
            ProblemDetail pd = handler.handleBadRequestException(
                    new BadRequestException("Unknown role: SUPERUSER"));

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
            assertThat(pd.getTitle()).isEqualTo("Bad Request");
            assertThat(pd.getDetail()).isEqualTo("Unknown role: SUPERUSER");
        }
    }

    @Nested
    @DisplayName("ForbiddenException (403)")
    class ForbiddenTests {

        @Test
        @DisplayName("→ 403 Forbidden")
        void returns403() {
            ProblemDetail pd = handler.handleForbiddenException(
                    new ForbiddenException("error.auth.forbidden", new Object[0], "Access denied to match."));

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
            assertThat(pd.getTitle()).isEqualTo("Forbidden");
            assertThat(pd.getDetail()).isEqualTo("Access denied to match.");
        }
    }

    // =========================================================================
    // ExternalServiceException → HTTP 503 + cause chaining
    //
    // Cause chaining matters because:
    //  - The ORIGINAL error is visible in the server log (e.g. "Connection refused to MinIO:9000")
    //  - The CLIENT sees only the high-level message ("External service error")
    //  - If we did not chain it, the logs would lose the context
    // =========================================================================

    @Nested
    @DisplayName("ExternalServiceException (503) – cause-láncolás")
    class ExternalServiceTests {

        @Test
        @DisplayName("→ 503 Service Unavailable, helyes title")
        void returns503() {
            ProblemDetail pd = handler.handleExternalService(
                    new ExternalServiceException("S3 upload failed"));

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
            assertThat(pd.getTitle()).isEqualTo("External Service Error");
            assertThat(pd.getDetail()).isEqualTo("S3 upload failed");
        }

        @Test
        @DisplayName("getCause() megőrzi az eredeti kivételt → a fix verifikálása (volt: initCause)")
        void causeConstructor_preservesCauseForLogging() {
            RuntimeException originalCause = new RuntimeException("Connection refused to MinIO:9000");
            ExternalServiceException ex =
                    new ExternalServiceException("MinIO nem érhető el", originalCause);

            // If we used initCause() (the old code), this would return NULL
            // on certain JVM implementations if super() was called with an empty message.
            assertThat(ex.getCause()).isSameAs(originalCause);
            assertThat(ex.getCause().getMessage()).isEqualTo("Connection refused to MinIO:9000");
        }

        @Test
        @DisplayName("A handler a cause szövegét NEM adja ki a kliensnek (biztonsági garancia)")
        void handler_doesNotLeakCauseMessageToClient() {
            RuntimeException internalError = new RuntimeException("Internal DB credentials exposed!");
            ExternalServiceException ex =
                    new ExternalServiceException("RabbitMQ unavailable", internalError);

            ProblemDetail pd = handler.handleExternalService(ex);

            // The text of the cause is NOT shown to the client:
            assertThat(pd.getDetail()).doesNotContain("DB credentials");
            assertThat(pd.getDetail()).isEqualTo("RabbitMQ unavailable");
            // On the server side, however, it remains available to the logger:
            assertThat(ex.getCause()).isSameAs(internalError);
        }
    }

    // =========================================================================
    // WebhookPayloadException → HTTP 400 + cause chaining
    // =========================================================================

    @Nested
    @DisplayName("WebhookPayloadException (400) – cause-láncolás")
    class WebhookPayloadTests {

        @Test
        @DisplayName("→ 400 Webhook Error, helyes title")
        void returns400() {
            ProblemDetail pd = handler.handleWebhookPayloadException(
                    new WebhookPayloadException("Missing 'status' field in webhook payload"));

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
            assertThat(pd.getTitle()).isEqualTo("Webhook Error");
            assertThat(pd.getDetail()).isEqualTo("Missing 'status' field in webhook payload");
        }

        @Test
        @DisplayName("getCause() megőrzi az eredeti parse kivételt → a fix verifikálása")
        void causeConstructor_preservesCause() {
            RuntimeException parseError = new RuntimeException("Unexpected token at position 42");
            WebhookPayloadException ex =
                    new WebhookPayloadException("Invalid JSON payload", parseError);

            assertThat(ex.getCause()).isSameAs(parseError);
            assertThat(ex.getMessage()).isEqualTo("Invalid JSON payload");
        }
    }

    // =========================================================================
    // Generic Exception → HTTP 500 (fallback "catch-all" handler)
    //
    // This handler catches ALL unexpected exceptions (NullPointerException, etc.)
    // The most important security element: internal details (stack trace, service names)
    // never get out to the client.
    // =========================================================================

    @Nested
    @DisplayName("Generikus Exception fallback (500 – belső részletek elrejtve)")
    class GenericExceptionTests {

        @Test
        @DisplayName("RuntimeException → 500, kliens csak általános üzenetet kap")
        void runtimeException_returns500_withGenericMessage() {
            RuntimeException ex = new RuntimeException(
                    "NullPointer in UserService.getUser – INTERNAL DETAIL");

            ProblemDetail pd = handler.handleGeneric(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
            assertThat(pd.getTitle()).isEqualTo("Internal Server Error");
            // The internal detail does not leak:
            assertThat(pd.getDetail()).doesNotContain("UserService");
            assertThat(pd.getDetail()).doesNotContain("INTERNAL DETAIL");
            assertThat(pd.getDetail()).isEqualTo("An unexpected error occurred.");
        }

        @Test
        @DisplayName("NullPointerException → 500, null pointer szöveg nem kerül a klienshez")
        void nullPointerException_returns500_safely() {
            NullPointerException ex = new NullPointerException("null at UserService.java:34");

            ProblemDetail pd = handler.handleGeneric(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
            assertThat(pd.getDetail()).isEqualTo("An unexpected error occurred.");
            assertThat(pd.getDetail()).doesNotContain("UserService");
        }

        @Test
        @DisplayName("IllegalStateException → 500, a belső állapot leírása sem kerül ki")
        void illegalStateException_returns500_safely() {
            IllegalStateException ex =
                    new IllegalStateException("Queue full – internal buffer capacity exceeded");

            ProblemDetail pd = handler.handleGeneric(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
            assertThat(pd.getDetail()).isEqualTo("An unexpected error occurred.");
        }
    }

    // =========================================================================
    // ConstraintViolationException → HTTP 400
    //
    // This exception class arises WHEN a validation error occurs on a JPA entity or
    // on a @Validated service bean – not at the controller level.
    // Not to be confused with the MethodArgumentNotValidException coming from @Valid!
    //
    // The reason for mocking: the ConstraintViolation<T> and Path interfaces cannot be
    // created with a plain new, so we "play" them with Mockito.
    // =========================================================================

    @Nested
    @DisplayName("ConstraintViolationException (JPA / @Validated service validáció → 400)")
    class ConstraintViolationTests {

        @Test
        @DisplayName("Egy megsértett mező → 400, az errors map tartalmazza a mezőt és üzenetét")
        void singleViolation_returns400WithFieldErrors() {
            ConstraintViolationException ex = new ConstraintViolationException(
                    Set.of(mockViolation("email", "must not be blank")));

            ProblemDetail pd = handler.handleConstraintViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
            assertThat(pd.getTitle()).isEqualTo("Validation Failed");

            @SuppressWarnings("unchecked")
            Map<String, List<String>> errors =
                    (Map<String, List<String>>) pd.getProperties().get("errors");
            assertThat(errors).containsKey("email");
            assertThat(errors.get("email")).contains("must not be blank");
        }

        @Test
        @DisplayName("Több megsértett mező → mindkét mező benne van az errors map-ben")
        void multipleViolations_allFieldsPresentInErrors() {
            ConstraintViolationException ex = new ConstraintViolationException(Set.of(
                    mockViolation("firstName", "must not be blank"),
                    mockViolation("email", "must be a valid email address")));

            ProblemDetail pd = handler.handleConstraintViolation(ex);

            @SuppressWarnings("unchecked")
            Map<String, List<String>> errors =
                    (Map<String, List<String>>) pd.getProperties().get("errors");
            assertThat(errors).containsKeys("firstName", "email");
        }

        @Test
        @DisplayName("Ugyanarra a mezőre több megszorítás is megsérülhet → mindkét üzenet megjelenik")
        void multipleViolationsOnSameField_allMessagesPresent() {
            ConstraintViolation<?> v1 = mockViolation("password", "must not be blank");
            ConstraintViolation<?> v2 = mockViolation("password", "size must be between 6 and 72");
            ConstraintViolationException ex = new ConstraintViolationException(Set.of(v1, v2));

            ProblemDetail pd = handler.handleConstraintViolation(ex);

            @SuppressWarnings("unchecked")
            Map<String, List<String>> errors =
                    (Map<String, List<String>>) pd.getProperties().get("errors");
            assertThat(errors.get("password"))
                    .contains("must not be blank", "size must be between 6 and 72");
        }

        /**
         * Helper method: creating a fake (mock) ConstraintViolation<T>.
         *
         * Why does it need mocking?
         * The ConstraintViolation and Path interfaces are part of the Jakarta Validation API.
         * Only the Jakarta Validator implementation (Hibernate Validator) creates
         * them when running a real Bean Validation – from a test setting we cannot
         * produce them easily. With Mockito we specify what getPropertyPath()
         * and getMessage() should return, without having to run a real validation.
         */
        private ConstraintViolation<?> mockViolation(String fieldName, String message) {
            ConstraintViolation<?> violation = mock(ConstraintViolation.class);
            Path path = mock(Path.class);
            Path.Node node = mock(Path.Node.class);
            when(node.getName()).thenReturn(fieldName);
            // The Path is an Iterable<Path.Node>, the handler iterates through it with a for-each loop
            when(path.iterator()).thenReturn(List.<Path.Node>of(node).iterator());
            when(violation.getPropertyPath()).thenReturn(path);
            when(violation.getMessage()).thenReturn(message);
            return violation;
        }
    }

    // =========================================================================
    // DataIntegrityViolationException → Classifying a database error
    //
    // When Hibernate/Spring Data encounters a database constraint violation (UNIQUE, NOT NULL,
    // FOREIGN KEY), Spring wraps it in a DataIntegrityViolationException.
    // The DatabaseErrorClassifier analyzes it and translates it into a human message.
    //
    // Order of classification:
    //  1. By SQL State code (e.g. 23505 = PostgreSQL UNIQUE violation)
    //  2. Text-based fallback if there is no SQL state (e.g. old JDBC drivers)
    // =========================================================================

    @Nested
    @DisplayName("DataIntegrityViolationException – SQL state és szöveg-alapú osztályozás")
    class DataIntegrityTests {

        @Test
        @DisplayName("UNIQUE constraint (SQL state 23505) → 409 Conflict")
        void uniqueViolation_bySqlState_returns409() {
            DataIntegrityViolationException ex = wrap(new SQLException("dup key", "23505"));

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(pd.getTitle()).isEqualTo("Database Error");
            assertThat(pd.getDetail()).isEqualTo("Resource already exists.");
        }

        @Test
        @DisplayName("NOT NULL constraint (SQL state 23502) → 400 Bad Request")
        void notNullViolation_bySqlState_returns400() {
            DataIntegrityViolationException ex = wrap(new SQLException("null val", "23502"));

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
            assertThat(pd.getDetail()).isEqualTo("Required field is missing.");
        }

        @Test
        @DisplayName("FOREIGN KEY constraint (SQL state 23503) → 409 Conflict")
        void foreignKeyViolation_bySqlState_returns409() {
            DataIntegrityViolationException ex = wrap(new SQLException("fk violation", "23503"));

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(pd.getDetail()).isEqualTo("Relationship violation.");
        }

        @Test
        @DisplayName("Ismeretlen 23xxx SQL state (pl. 23514 CHECK) → 409 általános constraint hiba")
        void unknownConstraintSqlState23xxx_returns409Generic() {
            DataIntegrityViolationException ex = wrap(new SQLException("check fail", "23514"));

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
            assertThat(pd.getDetail()).isEqualTo("Database constraint violated.");
        }

        @Test
        @DisplayName("Nincs SQL state, 'duplicate key' szöveg → 409 (szöveg-alapú fallback)")
        void noSqlState_duplicateKeyText_returns409() {
            // We simulate a JDBC driver that does not send an SQL state,
            // and only writes the cause into the error message.
            RuntimeException rootCause = new RuntimeException(
                    "ERROR: duplicate key value violates unique constraint \"users_email_key\"");
            DataIntegrityViolationException ex =
                    new DataIntegrityViolationException("constraint violation", rootCause);

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        }

        @Test
        @DisplayName("Nincs SQL state, 'null value in column' szöveg → 400 (szöveg-alapú fallback)")
        void noSqlState_nullValueText_returns400() {
            RuntimeException rootCause = new RuntimeException(
                    "ERROR: null value in column \"name\" violates not-null constraint");
            DataIntegrityViolationException ex =
                    new DataIntegrityViolationException("constraint violation", rootCause);

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        }

        @Test
        @DisplayName("Nincs SQL state, 'foreign key constraint' szöveg → 409 (szöveg-alapú fallback)")
        void noSqlState_foreignKeyText_returns409() {
            RuntimeException rootCause = new RuntimeException(
                    "ERROR: insert or update on table violates foreign key constraint");
            DataIntegrityViolationException ex =
                    new DataIntegrityViolationException("constraint violation", rootCause);

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        }

        /**
         * Helper method: wrapping an SQLException into a DataIntegrityViolationException.
         * This simulates how the Spring JPA layer wraps the database exceptions.
         */
        private DataIntegrityViolationException wrap(SQLException sqlEx) {
            return new DataIntegrityViolationException("constraint violation", sqlEx);
        }
    }

    // =========================================================================
    // TraceID – it must be present in every ProblemDetail response
    //
    // The traceId is important because:
    //  - The client can send it in an error report ("I got this traceId at the error")
    //  - In the server log the whole request can be found by the traceId
    //  - It links the client error with the server log entries
    // =========================================================================

    @Nested
    @DisplayName("TraceID és timestamp – minden hibában jelen vannak")
    class TraceIdTests {

        @Test
        @DisplayName("Ha MDC-ben nincs traceId, UUID-t generál a handler")
        void noMdcTraceId_generatesRandomUuid() {
            ProblemDetail pd = handler.handleNotFound(new NotFoundException("not found"));

            Object traceId = pd.getProperties().get("traceId");
            assertThat(traceId).isNotNull().isInstanceOf(String.class);
            // UUID format: 8-4-4-4-12 → 36 characters in total
            assertThat((String) traceId).hasSize(36);
        }

        @Test
        @DisplayName("Ha MDC-ben van traceId (Request Filterből), azt veszi át – nem generál újat")
        void mdcTraceId_isUsedInProblemDetail() {
            // In the real application an HTTP filter loads the traceId into the MDC
            MDC.put("traceId", "trace-from-request-filter-abc123");
            try {
                ProblemDetail pd = handler.handleNotFound(new NotFoundException("not found"));

                assertThat(pd.getProperties().get("traceId"))
                        .isEqualTo("trace-from-request-filter-abc123");
            } finally {
                MDC.remove("traceId");
            }
        }

        @Test
        @DisplayName("timestamp mező Instant típusú (ISO-8601 formátum JSON-ben)")
        void timestampProperty_isInstant() {
            ProblemDetail pd = handler.handleGeneric(new RuntimeException("error"));

            assertThat(pd.getProperties().get("timestamp"))
                    .isNotNull()
                    .isInstanceOf(java.time.Instant.class);
        }

        @Test
        @DisplayName("500-as hibánál is van traceId (hogy a logból megtalálhassa a fejlesztő)")
        void genericException_alsoContainsTraceId() {
            ProblemDetail pd = handler.handleGeneric(new RuntimeException("crash"));

            assertThat(pd.getProperties().get("traceId")).isNotNull();
        }

        @Test
        @DisplayName("DataIntegrityViolation hibánál is van traceId és timestamp")
        void dataIntegrityViolation_alsoHasTraceIdAndTimestamp() {
            DataIntegrityViolationException ex =
                    new DataIntegrityViolationException("constraint", new SQLException("dup", "23505"));

            ProblemDetail pd = handler.handleDataIntegrityViolation(ex);

            assertThat(pd.getProperties()).containsKey("traceId");
            assertThat(pd.getProperties()).containsKey("timestamp");
        }
    }

    // =========================================================================
    // AppException inheritance hierarchy and constructors
    // =========================================================================

    @Nested
    @DisplayName("AppException hierarchia és konstruktorok")
    class HierarchyAndConstructorTests {

        @Test
        @DisplayName("NotFoundException → AppException → RuntimeException (unchecked)")
        void notFoundException_fullHierarchy() {
            NotFoundException ex = new NotFoundException("not found");

            assertThat(ex).isInstanceOf(AppException.class);
            assertThat(ex).isInstanceOf(RuntimeException.class);
            // Unchecked: no need to declare throws, it "bubbles up" to the GlobalExceptionHandler
            // does not inherit directly from Throwable – the superclass is AppException, not Throwable
            assertThat(ex.getClass().getSuperclass()).isNotEqualTo(Throwable.class);
        }

        @Test
        @DisplayName("Minden AppException leszármazott RuntimeException (unchecked kivétel)")
        void allAppExceptionsAreUnchecked() {
            assertThat(new NotFoundException("e")).isInstanceOf(RuntimeException.class);
            assertThat(new ConflictException("e")).isInstanceOf(RuntimeException.class);
            assertThat(new BadRequestException("e")).isInstanceOf(RuntimeException.class);
            assertThat(new ExternalServiceException("e")).isInstanceOf(RuntimeException.class);
            assertThat(new WebhookPayloadException("e")).isInstanceOf(RuntimeException.class);
            assertThat(new FieldConflictException("f", null, null, "e"))
                    .isInstanceOf(RuntimeException.class);
        }

        @Test
        @DisplayName("Fallback konstruktornál messageCode null, messageArgs üres tömb")
        void fallbackOnlyConstructor_messageCodeNullAndArgsEmpty() {
            NotFoundException ex = new NotFoundException("just a fallback message");

            assertThat(ex.getMessageCode()).isNull();
            assertThat(ex.getMessageArgs()).isEmpty();
            assertThat(ex.getMessage()).isEqualTo("just a fallback message");
        }

        @Test
        @DisplayName("messageCode + args konstruktornál mindkét érték helyesen tárolódik")
        void messageCodeConstructor_storesCodeAndArgs() {
            Object[] args = {"john@example.com"};
            NotFoundException ex = new NotFoundException(
                    "error.user.not_found", args, "User not found: john@example.com");

            assertThat(ex.getMessageCode()).isEqualTo("error.user.not_found");
            assertThat(ex.getMessageArgs()).containsExactly("john@example.com");
            assertThat(ex.getMessage()).isEqualTo("User not found: john@example.com");
        }

        @Test
        @DisplayName("Null args tömb esetén messageArgs üres tömbbé konvertálódik (nem null)")
        void nullArgs_convertedToEmptyArray() {
            NotFoundException ex = new NotFoundException("error.user.not_found", null, "fallback");

            // An empty array instead of null → we avoid a NullPointerException in the handler
            assertThat(ex.getMessageArgs()).isNotNull().isEmpty();
        }
    }
}
