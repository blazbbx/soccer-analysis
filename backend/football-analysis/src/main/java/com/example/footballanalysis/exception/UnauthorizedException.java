package com.example.footballanalysis.exception;

/**
 * 401 Unauthorized – when the authentication required for the request is missing or unusable.
 */
public class UnauthorizedException extends AppException {
    public UnauthorizedException(String fallbackMessage) {
        super(fallbackMessage);
    }

    public UnauthorizedException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}