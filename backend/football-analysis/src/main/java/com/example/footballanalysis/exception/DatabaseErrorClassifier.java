package com.example.footballanalysis.exception;

import org.springframework.http.HttpStatus;

import java.sql.SQLException;
import java.util.Locale;

/**
 * Internal helper class for the fine-grained analysis of the runtime errors originating
 * from the database (JPA/Hibernate and the underlying SQL driver).
 */
final class DatabaseErrorClassifier {

    // Known PostgreSQL / generic SQL State codes
    private static final String SQL_STATE_UNIQUE_VIOLATION = "23505";
    private static final String SQL_STATE_NOT_NULL_VIOLATION = "23502";
    private static final String SQL_STATE_FOREIGN_KEY_VIOLATION = "23503";

    private DatabaseErrorClassifier() {
    }

    /**
     * Examines the low-level database exception and translates it into a status code
     * and a message key that we can interpret.
     */
    static ClassifiedDatabaseError classify(Throwable throwable) {
        SQLException sqlException = findSQLException(throwable);
        
        // 1. As a first step we try to classify the error by the official, standardized SQLSTATE code
        if (sqlException != null) {
            ClassifiedDatabaseError bySqlState = classifyBySqlState(sqlException.getSQLState());
            if (bySqlState != null) {
                return bySqlState;
            }
        }

        // 2. Fallback solution: if the driver did not send a proper SQL state for some reason,
        // we do a regex-like string pattern matching on the deepest cause of the error (root_cause_message).
        String message = findMostSpecificMessage(throwable).toLowerCase(Locale.ROOT);

        if (message.contains("duplicate key") || message.contains("unique constraint")) {
            return new ClassifiedDatabaseError(HttpStatus.CONFLICT, "error.database.unique");
        }
        if (message.contains("not-null constraint") || message.contains("null value in column")) {
            return new ClassifiedDatabaseError(HttpStatus.BAD_REQUEST, "error.database.not_null");
        }
        if (message.contains("foreign key constraint")) {
            return new ClassifiedDatabaseError(HttpStatus.CONFLICT, "error.database.foreign_key");
        }

        // 3. If we could not say anything about it, a generic Constraint error remains
        return new ClassifiedDatabaseError(HttpStatus.CONFLICT, "error.database.constraint");
    }

    private static ClassifiedDatabaseError classifyBySqlState(String sqlState) {
        if (sqlState == null || sqlState.isBlank()) {
            return null;
        }

        return switch (sqlState) {
            case SQL_STATE_UNIQUE_VIOLATION -> new ClassifiedDatabaseError(
                    HttpStatus.CONFLICT,
                    "error.database.unique"
            );
            case SQL_STATE_NOT_NULL_VIOLATION -> new ClassifiedDatabaseError(
                    HttpStatus.BAD_REQUEST,
                    "error.database.not_null"
            );
            case SQL_STATE_FOREIGN_KEY_VIOLATION -> new ClassifiedDatabaseError(
                    HttpStatus.CONFLICT,
                    "error.database.foreign_key"
            );
            default -> sqlState.startsWith("23")
                    ? new ClassifiedDatabaseError(HttpStatus.CONFLICT, "error.database.constraint")
                    : null;
        };
    }

    private static SQLException findSQLException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SQLException sqlException) {
                return sqlException;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String findMostSpecificMessage(Throwable throwable) {
        Throwable current = throwable;
        String lastMessage = "";

        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                lastMessage = current.getMessage();
            }
            current = current.getCause();
        }

        return lastMessage;
    }

    record ClassifiedDatabaseError(HttpStatus status, String message) {
    }
}
