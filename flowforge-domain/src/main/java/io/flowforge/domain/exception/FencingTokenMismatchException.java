package io.flowforge.domain.exception;

/**
 * Raised when a worker presents a stale fencing token against a newer execution lease.
 */
public class FencingTokenMismatchException extends FlowForgeDomainException {
    public FencingTokenMismatchException(String jobId, long presentedToken) {
        super(
                "FENCING_TOKEN_MISMATCH",
                "Rejected stale fencing token %d for job %s".formatted(presentedToken, jobId)
        );
    }
}
