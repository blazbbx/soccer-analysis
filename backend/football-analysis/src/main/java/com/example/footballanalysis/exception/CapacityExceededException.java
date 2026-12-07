package com.example.footballanalysis.exception;

/**
 * 503: the server is at a capacity limit it keeps on purpose, so the client should try again later.
 * Not an error of the server: the GlobalExceptionHandler logs it without a stack trace, and the place that
 * refuses logs a summary instead, because at the limit many clients are refused at once and retry.
 */
public class CapacityExceededException extends AppException {
    public CapacityExceededException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
