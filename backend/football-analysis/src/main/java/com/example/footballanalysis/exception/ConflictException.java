package com.example.footballanalysis.exception;

/**
 * 409 Conflict – when a resource already exists (e.g. email already taken).
 */
public class ConflictException extends AppException {
    public ConflictException(String fallbackMessage) {
        super(fallbackMessage);
    }

    public ConflictException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
