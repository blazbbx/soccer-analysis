package com.example.footballanalysis.exception;

/**
 * 400 Bad Request – when the content of the request is invalid (e.g. unknown role).
 */
public class BadRequestException extends AppException {
    public BadRequestException(String fallbackMessage) {
        super(fallbackMessage);
    }

    public BadRequestException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
