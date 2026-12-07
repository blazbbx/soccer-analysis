package com.example.footballanalysis.exception;

/**
 * 429: the caller holds as much of something as one user may, for example open team chats, and should try again
 * once one is given back. A limit of the caller, not a fault of the server: the GlobalExceptionHandler logs it
 * without a stack trace.
 */
public class TooManyRequestsException extends AppException {
    public TooManyRequestsException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
