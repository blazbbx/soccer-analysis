package com.example.footballanalysis.exception;

/**
 * 404 Not Found – when an entity (User, Team, Match, etc.) cannot be found in the database.
 */
public class NotFoundException extends AppException {
    public NotFoundException(String fallbackMessage) {
        super(fallbackMessage);
    }

    public NotFoundException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
