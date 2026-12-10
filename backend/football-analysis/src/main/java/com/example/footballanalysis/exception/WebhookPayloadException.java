package com.example.footballanalysis.exception;

/**
 * Thrown for a faulty or incomplete webhook payload.
 *
 * If the original parse exception is also available, pass it as the cause parameter,
 * so that the full cause chain is visible in the server log.
 */
public class WebhookPayloadException extends AppException {
    public WebhookPayloadException(String fallbackMessage) {
        super(fallbackMessage);
    }

    /**
     * Cause-chaining constructor.
     * It used to be initCause(cause) – fixed: super(fallbackMessage, cause)
     * − the same reason as in the case of ExternalServiceException.
     */
    public WebhookPayloadException(String fallbackMessage, Throwable cause) {
        super(fallbackMessage, cause);
    }

    public WebhookPayloadException(String messageCode, Object[] messageArgs, String fallbackMessage) {
        super(messageCode, messageArgs, fallbackMessage);
    }
}
