package io.flowforge.domain.exception;

/**
 * Base class for all domain invariant violations.
 */
public class FlowForgeDomainException extends RuntimeException {
    private final String errorCode;

    public FlowForgeDomainException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
