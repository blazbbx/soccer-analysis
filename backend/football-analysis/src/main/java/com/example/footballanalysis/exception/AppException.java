package com.example.footballanalysis.exception;

import org.springframework.lang.Nullable;

/**
 * Common base class of all application-level exceptions.
 *
 * It has two kinds of constructors:
 *   1. Text only: AppException("User not found")
 *      → The GlobalExceptionHandler gives the raw message to the client.
 *
 *   2. Key + args + fallback: AppException("error.user.not_found", new Object[]{id}, "User not found: " + id)
 *      → The GlobalExceptionHandler translates it from the MessageSource for the desired locale,
 *         and if the key is not found, it falls back to the fallback text.
 *
 * Cause chaining:
 *   If we also want to preserve the original (triggering) exception (e.g. the exception thrown by a 3rd party call),
 *   the constructors that take a Throwable cause parameter have to be used.
 *   IMPORTANT: always pass the cause with the super(message, cause) call –
 *   never use initCause(), because that breaks the cause handling based on the constructor chain.
 */
public abstract class AppException extends RuntimeException {

    @Nullable
    private final String messageCode;
    private final Object[] messageArgs;

    protected AppException(String fallbackMessage) {
        super(fallbackMessage);
        this.messageCode = null;
        this.messageArgs = new Object[0];
    }

    /**
     * Constructor supporting cause chaining.
     * Use it when you also want to preserve the original exception (cause) in the log,
     * for example: throw new ExternalServiceException("MinIO is not reachable", ioException)
     */
    protected AppException(String fallbackMessage, Throwable cause) {
        super(fallbackMessage, cause);
        this.messageCode = null;
        this.messageArgs = new Object[0];
    }

    protected AppException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(fallbackMessage);
        this.messageCode = messageCode;
        this.messageArgs = messageArgs != null ? messageArgs : new Object[0];
    }

    protected AppException(String messageCode, Object[] messageArgs, String fallbackMessage, Throwable cause) {
        super(fallbackMessage, cause);
        this.messageCode = messageCode;
        this.messageArgs = messageArgs != null ? messageArgs : new Object[0];
    }

    @Nullable
    public String getMessageCode() {
        return messageCode;
    }

    public Object[] getMessageArgs() {
        return messageArgs;
    }
}
