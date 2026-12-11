package com.example.footballanalysis.exception;

/**
 * Field-level business conflict – a ConflictException that knows which field the problem is in.
 *
 * Example:
 *   throw new FieldConflictException("email",
 *           "error.user.email.conflict", new Object[]{req.email()},
 *           "Email already in use: " + req.email());
 *
 * As a result, the GlobalExceptionHandler returns the following JSON (409):
 * {
 *   "status":  409,
 *   "title":   "Resource Conflict",
 *   "detail":  "Email already in use: test@example.com",
 *   "errors":  { "email": ["Email already in use: test@example.com"] }
 * }
 *
 * This way the frontend can handle a ConflictException from the same $.errors.{field} structure
 * as the @Valid validation errors.
 */
public class FieldConflictException extends ConflictException {

    private final String field;

    public FieldConflictException(String field, String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
