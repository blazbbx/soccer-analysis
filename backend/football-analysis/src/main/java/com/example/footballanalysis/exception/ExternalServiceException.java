package com.example.footballanalysis.exception;

/**
 * 502/503-type external integration error: MinIO, RabbitMQ, presigner, etc.
 *
 * If the original (triggering) exception is also available (e.g. an SDK IOException),
 * always pass it as the cause parameter – so getCause() returns a value correctly,
 * and the cause also appears in the server log.
 */
public class ExternalServiceException extends AppException {
    public ExternalServiceException(String fallbackMessage) {
        super(fallbackMessage);
    }

    /**
     * Cause-chaining constructor.
     * It used to be initCause(cause) – this is wrong: initCause() binds the cause only afterwards,
     * and some loggers/frameworks do not take it into account properly.
     * Now it is super(fallbackMessage, cause) – it calls the AppException(String, Throwable) constructor,
     * which chains the cause correctly through RuntimeException(String, Throwable).
     */
    public ExternalServiceException(String fallbackMessage, Throwable cause) {
        super(fallbackMessage, cause);
    }

    public ExternalServiceException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }

    public ExternalServiceException(String messageCode, Object[] messageArgs, String fallbackMessage, Throwable cause) {
        super(messageCode, messageArgs, fallbackMessage, cause);
    }
}
