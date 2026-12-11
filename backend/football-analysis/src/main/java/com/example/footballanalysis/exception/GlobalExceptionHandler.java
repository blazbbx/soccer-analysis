package com.example.footballanalysis.exception;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Global exception handler – centralizes the handling of all application-level exceptions (Exception).
 * The @RestControllerAdvice annotation means that this class is a "catch-all net" (interceptor),
 * which automatically hooks in for every error that escapes from any @RestController.
 *
 * Goals:
 * 1. Avoiding code duplication: there is no need to write try-catch blocks into every Controller method.
 * 2. Standardization: every error reaches the client in an RFC 7807 standard (ProblemDetail) JSON format.
 * 3. Security: prevents internal server/database information (stack traces) from leaking out towards the frontend.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String TRACE_ID_PROPERTY = "traceId";
    private static final String TIMESTAMP_PROPERTY = "timestamp";
    private static final String ERRORS_PROPERTY = "errors";
    private static final String VALIDATION_DEFAULT_MESSAGE_CODE = "error.validation.default";
    private static final String AUTH_FORBIDDEN_MESSAGE_CODE = "error.auth.forbidden";


    private final MessageSource messageSource;

    public GlobalExceptionHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    // ------------------------------------------------------------------------
    // Standard Override methods (TraceID, ProblemDetail customization)
    // ------------------------------------------------------------------------

    /**
     * Extends the default Spring error object (ProblemDetail) with custom fields.
     * Every supported built-in exception is converted to JSON based on this.
     */
    @Override
    protected ProblemDetail createProblemDetail(Exception ex, HttpStatusCode status, String defaultDetail, String detailMessageCode, Object[] detailMessageArguments, WebRequest request) {
        // Fetches the trace ID from the logging context (MDC), with which we can link the log entries of the incoming request
        // and the error that blew up in log analysis systems.
        String traceId = MDC.get(TRACE_ID_PROPERTY);
        if (traceId == null) {
            traceId = UUID.randomUUID().toString();
            log.debug("No traceId found in MDC. Generated new one: {}", traceId);
        }

        // Creating the ProblemDetail according to the built-in logic
        ProblemDetail problemDetail = super.createProblemDetail(ex, status, defaultDetail, detailMessageCode, detailMessageArguments, request);

        // Attaching further custom properties (these end up in the outgoing JSON)
        problemDetail.setProperty(TRACE_ID_PROPERTY, traceId);
        problemDetail.setProperty(TIMESTAMP_PROPERTY, java.time.Instant.now());

        return problemDetail;
    }

    /**
     * Called for every error handled by the internal rules of Spring MVC.
     * Here we do central logging so that internal errors do not get lost either.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        logHandledException(ex, statusCode, ex.getMessage());
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    // ------------------------------------------------------------------------
    // Validation Errors (Spring MVC @Valid)
    // ------------------------------------------------------------------------

    /**
     * This method is called when one of the conditions of a @Valid annotation (e.g. @NotNull, @Email)
     * on the incoming DTO in a Controller fails.
     * Its purpose is to catch the raw error messages and organize them
     * into a nicely formatted Map structured by field names.
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problemDetail = createProblemDetail(ex, status, "Validation failed", VALIDATION_DEFAULT_MESSAGE_CODE, new Object[0], request);

        // We group the validation errors by field name. Map: "field name" -> ["Error 1", "Error 2"]
        Map<String, List<String>> validationErrors = new LinkedHashMap<>();

        ex.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField)) // Sorting: so that the frontend always receives them in the same order
                .forEach(fieldError -> {
                    String fieldName = fieldError.getField();
                    
                    // Localization (i18n): we try to read the key from the built-in properties files (messages_hu.properties)
                    String resolved = messageSource.getMessage(fieldError, LocaleContextHolder.getLocale());

                    validationErrors.computeIfAbsent(fieldName, k -> new ArrayList<>()).add(resolved);
                });

        // We add the cleaned-up Map to the response JSON under an "errors" key
        problemDetail.setProperty(ERRORS_PROPERTY, validationErrors);
        problemDetail.setTitle(resolveMessage(VALIDATION_DEFAULT_MESSAGE_CODE, "Validation Failed"));
        logHandledException(ex, status, "Validation failed");

        return createResponseEntity(problemDetail, headers, status, request);
    }

    /**
     * A multipart törzs nagyobb a {@code spring.servlet.multipart} korlátnál. A klub adatkezelési tájékoztatójánál
     * (az egyetlen multipart végpont) ez a terv szerinti 400 {@code error.medical.notice_too_large};
     * máshol marad a Spring alapértelmezett 413-a.
     */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex, HttpHeaders headers,
                                                                          HttpStatusCode status, WebRequest request) {
        String path = request instanceof ServletWebRequest servletRequest ? servletRequest.getRequest().getRequestURI() : "";
        if (path == null || !path.endsWith("/medical-notice")) {
            return super.handleMaxUploadSizeExceededException(ex, headers, status, request);
        }
        String detail = resolveMessage("error.medical.notice_too_large", "The privacy notice can be at most 5 MB.");
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problemDetail.setTitle("Bad Request");
        enrichProblemDetail(problemDetail);
        logHandledException(ex, HttpStatus.BAD_REQUEST, detail);
        return createResponseEntity(problemDetail, headers, HttpStatus.BAD_REQUEST, request);
    }

    // ------------------------------------------------------------------------
    // JPA / Hibernate Validation Errors (@Validated)
    // ------------------------------------------------------------------------

    /**
     * Raised on validation at the JPA (database entity) or Service layer level.
     * Returns an HTTP 400 Bad Request error, since the content of the request is invalid (e.g. missing @NotNull fields).
     * The response is returned in a structured form, broken down by the affected fields.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        problemDetail.setTitle(resolveMessage("error.validation.default", "Validation Failed"));

        Map<String, List<String>> validationErrors = new LinkedHashMap<>();

        // Here we iterate over the constraints themselves
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String fieldName = extractFieldName(violation.getPropertyPath());
            String message = violation.getMessage(); // Usually already resolved text (from i18n)

            validationErrors.computeIfAbsent(fieldName, k -> new ArrayList<>()).add(message);
        }

        problemDetail.setProperty(ERRORS_PROPERTY, validationErrors);
        // Since the response is generated only from here on, we have to extend it with the traceId manually:
        enrichProblemDetail(problemDetail);
        logHandledException(ex, HttpStatus.BAD_REQUEST, "Validation failed");

        return problemDetail;
    }

    /**
     * Extracts the exact property name from the path of a ConstraintViolation.
     * E.g.: methodName.parameterName.fieldName -> keeps only the last "fieldName".
     */
    private String extractFieldName(Path path) {
        String fieldName = null;
        for (Path.Node node : path) {
            fieldName = node.getName();
        }
        return fieldName != null ? fieldName : "unknown";
    }

    // ------------------------------------------------------------------------
    // Database & Integrity Errors
    // ------------------------------------------------------------------------

    /**
     * Catches native database-level errors (e.g. violations of foreign-key or unique constraints).
     * Usually returns an HTTP 409 Conflict error (or another status code depending on the type of the problem),
     * thereby hiding the details of the internal SQL exception and signalling the operational conflict in a response with an understandable format.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        // We pass it to the analyzer to tell us what caused it (e.g. unique violation, foreign key violation, not null)
        DatabaseErrorClassifier.ClassifiedDatabaseError classified = DatabaseErrorClassifier.classify(ex);

        // We translate the error key returned by the analyzer into the local language
        String localizedDetail = resolveMessage(classified.message(), "Database error occurred");

        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(classified.status(), localizedDetail);
        problemDetail.setTitle("Database Error");
        problemDetail.setType(URI.create("urn:problem-type:database-error"));

        enrichProblemDetail(problemDetail);
        logHandledException(ex, classified.status(), localizedDetail);
        return problemDetail;
    }

    /**
     * Called in case of a field-level conflict (FieldConflictException).
     * Returns an HTTP 409 Conflict status code, supplemented with the exact indication of the problematic field.
     * We use it when the operation cannot be performed because of a specific piece of data (e.g. an already taken email address).
     */
    @ExceptionHandler(FieldConflictException.class)
    public ProblemDetail handleFieldConflict(FieldConflictException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problemDetail.setTitle("Resource Conflict");
        problemDetail.setProperty("errors", Map.of(ex.getField(), List.of(detail)));
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.CONFLICT, detail);
        return problemDetail;
    }

    /**
     * Ütközés, amely extra mezőket is visz a válaszban (pl. hány rekordot érintene egy megerősítendő művelet).
     */
    @ExceptionHandler(ConflictWithPropertiesException.class)
    public ProblemDetail handleConflictWithProperties(ConflictWithPropertiesException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problemDetail.setTitle("Resource Conflict");
        ex.getProperties().forEach(problemDetail::setProperty);
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.CONFLICT, detail);
        return problemDetail;
    }

    /** Someone else changed the same row in the meantime: the client reloads, nothing was overwritten. */
    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(org.springframework.orm.ObjectOptimisticLockingFailureException ex) {
        return handleConflict(new ConflictException("error.concurrent_update", new Object[0], "Someone else changed this in the meantime."));
    }

    /**
     * Handles our own business-logic conflicts (ConflictException).
     * Sends a response with HTTP 409 Conflict to the client.
     * We throw it in cases when the current state of the resource does not allow the operation (e.g. the user already exists).
     */
    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problemDetail.setTitle("Resource Conflict");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.CONFLICT, detail);
        return problemDetail;
    }

    // ------------------------------------------------------------------------
    // Custom & Other Exceptions
    // ------------------------------------------------------------------------

    /**
     * Runs when the requested resource is missing (NotFoundException).
     * Results in an HTTP 404 Not Found error, which tells the client
     * that the item with the requested ID cannot be found in the database or in the system.
     */
    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail handleNotFound(NotFoundException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, detail);
        problemDetail.setTitle("Resource Not Found");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.NOT_FOUND, detail);
        return problemDetail;
    }

    /**
     * Serves to catch general bad or invalid requests (BadRequestException).
     * The server returns an HTTP 400 Bad Request code.
     * We throw this error when the request is logically or formally incorrect, or cannot be interpreted.
     */
    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadRequestException(BadRequestException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problemDetail.setTitle("Bad Request");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.BAD_REQUEST, detail);
        return problemDetail;
    }

    /**
     * Activated for missing or invalid authentication data (UnauthorizedException).
     * Sets an HTTP 401 Unauthorized error code in the response,
     * which tells the client that signing in / proper authentication is required to reach the endpoint.
     */
    @ExceptionHandler(UnauthorizedException.class)
    public ProblemDetail handleUnauthorizedException(UnauthorizedException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, detail);
        problemDetail.setTitle("Unauthorized");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.UNAUTHORIZED, detail);
        return problemDetail;
    }

    @ExceptionHandler(ForbiddenException.class)
    public ProblemDetail handleForbiddenException(ForbiddenException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, detail);
        problemDetail.setTitle("Forbidden");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.FORBIDDEN, detail);
        return problemDetail;
    }

    /**
     * Runs for requests that are authenticated but lack the proper permissions (AuthorizationDeniedException).
     * Returns an HTTP 403 Forbidden error, indicating that the user
     * has no authorization to perform the requested operation.
     */
    @ExceptionHandler(AuthorizationDeniedException.class)
    public ProblemDetail handleAuthorizationDeniedException(AuthorizationDeniedException ex) {
        String detail = resolveMessage(AUTH_FORBIDDEN_MESSAGE_CODE, "Access denied.");
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, detail);
        problemDetail.setTitle("Forbidden");
        enrichProblemDetail(problemDetail);
        logHandledException(ex, HttpStatus.FORBIDDEN, detail);
        return problemDetail;
    }

    /**
     * Runs on a type-conversion error of URL parameters or query parameters (@PathVariable, @RequestParam mismatch).
     * Results in an HTTP 400 Bad Request error, naming the faulty parameter and its expected type,
     * warning the client, for example, that it sent text instead of a number/UUID.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String detail = String.format("Invalid format for parameter '%s': '%s'.", ex.getName(), ex.getValue());
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problemDetail.setTitle("Type Mismatch");
        enrichProblemDetail(problemDetail);
        logHandledException(ex, HttpStatus.BAD_REQUEST, detail);
        return problemDetail;
    }

    /**
     * Invoked for invalid incoming webhook data (WebhookPayloadException).
     * Returns an HTTP 400 Bad Request code, indicating that the
     * webhook content coming from the external system cannot be processed by us.
     */
    @ExceptionHandler(WebhookPayloadException.class)
    public ProblemDetail handleWebhookPayloadException(WebhookPayloadException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problemDetail.setTitle("Webhook Error");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.BAD_REQUEST, detail);
        return problemDetail;
    }

    /**
     * Handles the errors that occur when calling external services (e.g. APIs, integrations) (ExternalServiceException).
     * Issues an HTTP 503 Service Unavailable error, indicating to the client
     * that the external dependency required by the function is temporarily unavailable or not responding.
     */
    @ExceptionHandler(ExternalServiceException.class)
    public ProblemDetail handleExternalService(ExternalServiceException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail);
        problemDetail.setTitle("External Service Error");
        enrichProblemDetail(problemDetail, ex);
        logHandledException(ex, HttpStatus.SERVICE_UNAVAILABLE, detail);
        return problemDetail;
    }

    /**
     * Egy felhasználóra szabott korlát elérése (TooManyRequestsException), például a felhasználónként nyitható
     * csapatchatek száma. 429 Too Many Requests, Retry-After fejléccel. Nem szerverhiba, ezért stack trace nélkül,
     * debug szinten naplózza, mert a kliens a korlátnál újra és újra próbálkozik.
     */
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ProblemDetail> handleTooManyRequests(TooManyRequestsException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, detail);
        problemDetail.setTitle("Too Many Requests");
        enrichProblemDetail(problemDetail, ex);
        log.atDebug()
                .setMessage("Refused at a per-user limit: {}")
                .addArgument(detail)
                .addKeyValue("event_type", "PER_USER_LIMIT_EXCEEDED")
                .addKeyValue("status", HttpStatus.TOO_MANY_REQUESTS.value())
                .log();
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "30")
                .body(problemDetail);
    }

    /**
     * A szándékos kapacitáskorlát elérése (CapacityExceededException), például a nyitott csapatchatek felső
     * határa. 503 Service Unavailable, Retry-After fejléccel. Nem szerverhiba, ezért stack trace nélkül, debug
     * szinten naplózza: a korlátnál egyszerre sok kliens kap elutasítást, és a hívó helyen egy összesítő sor
     * jelzi, hány kérés járt így.
     */
    @ExceptionHandler(CapacityExceededException.class)
    public ResponseEntity<ProblemDetail> handleCapacityExceeded(CapacityExceededException ex) {
        String detail = resolveExceptionDetail(ex);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail);
        problemDetail.setTitle("Server Busy");
        enrichProblemDetail(problemDetail, ex);
        log.atDebug()
                .setMessage("Refused at a capacity limit: {}")
                .addArgument(detail)
                .addKeyValue("event_type", "CAPACITY_EXCEEDED")
                .addKeyValue("status", HttpStatus.SERVICE_UNAVAILABLE.value())
                .log();
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "30")
                .body(problemDetail);
    }

    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(
            NoResourceFoundException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        String path = request.getDescription(false).replace("uri=", "");
        String detail = "Resource not found: " + path;

        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, detail);
        problemDetail.setTitle("Resource Not Found");
        enrichProblemDetail(problemDetail);
        logHandledException(ex, status, detail);

        return createResponseEntity(problemDetail, headers, status, request);
    }

    /**
     * Fallback (catch-all) error handler for every other exception (Exception) that is not handled by a dedicated handler.
     * Returns an HTTP 500 Internal Server Error code. For security reasons it hides the concrete cause of the error
     * and the stack trace from the client, and conveys only a generic error message,
     * while in our own log we store the problem together with a TraceID.
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGeneric(Exception ex) {
        String detail = resolveMessage("error.internal_server_error", "An unexpected server error occurred.");
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, detail);
        problemDetail.setTitle("Internal Server Error");
        enrichProblemDetail(problemDetail);
        logHandledException(ex, HttpStatus.INTERNAL_SERVER_ERROR, detail);
        return problemDetail;
    }

    // ------------------------------------------------------------------------
    // Helper Methods
    // ------------------------------------------------------------------------

    private void enrichProblemDetail(ProblemDetail problemDetail) {
        String traceId = MDC.get(TRACE_ID_PROPERTY);
        if (traceId == null) {
            traceId = UUID.randomUUID().toString();
        }
        problemDetail.setProperty(TRACE_ID_PROPERTY, traceId);
        problemDetail.setProperty(TIMESTAMP_PROPERTY, java.time.Instant.now());
    }

    /** The message code goes along as {@code code}, so the client can tell the cases of one status apart. */
    private void enrichProblemDetail(ProblemDetail problemDetail, AppException ex) {
        enrichProblemDetail(problemDetail);
        if (ex.getMessageCode() != null) {
            problemDetail.setProperty("code", ex.getMessageCode());
        }
    }

    private String resolveMessage(String code, String defaultMessage) {
        try {
            return messageSource.getMessage(code, null, defaultMessage, LocaleContextHolder.getLocale());
        } catch (Exception e) {
            return defaultMessage;
        }
    }

    /**
     * If the exception contains a messageCode, it translates it from the MessageSource for the desired locale.
     * Otherwise it returns the raw getMessage() text.
     */
    private String resolveExceptionDetail(AppException ex) {
        if (ex.getMessageCode() != null) {
            Object[] messageArgs = ex.getMessageArgs();
                return messageSource.getMessage(
                    ex.getMessageCode(),
                    messageArgs == null ? new Object[0] : messageArgs,
                    ex.getMessage(),
                    LocaleContextHolder.getLocale()
                );
        }
        return ex.getMessage();
    }

    private void logHandledException(Exception ex, HttpStatusCode statusCode, String detail) {
        String detailValue = detail != null ? detail : ex.getMessage();
        int status = statusCode.value();
        String exceptionType = ex.getClass().getSimpleName();

        if (status >= 500) {
            // SERVER-SIDE ERROR (ERROR) - with a stack trace
            log.atError()
                    .setCause(ex)
                    .setMessage("Server error encountered: {}")
                    .addArgument(detailValue)
                    .addKeyValue("event_type", "SERVER_ERROR")
                    .addKeyValue("status", status)
                    .addKeyValue("exception_type", exceptionType)
                    .addKeyValue("error_detail", detailValue)
                    .log();
        } else {
            // CLIENT-SIDE ERROR (INFO) - no stack trace, but the details are included!
            log.atInfo()
                    .setMessage("Client request error: {}")
                    .addArgument(detailValue)
                    .addKeyValue("event_type", "CLIENT_ERROR")
                    .addKeyValue("status", status)
                    .addKeyValue("exception_type", exceptionType)
                    .addKeyValue("error_detail", detailValue)
                    .log();
        }
    }
}