package io.flowforge.domain.model;

/**
 * Outcome recorded for an individual {@code JobAttempt}.
 */
public enum AttemptOutcome {
    RUNNING,
    SUCCEEDED,
    FAILED_TRANSIENT,
    FAILED_TERMINAL,
    LEASE_EXPIRED,
    FENCED_OUT,
    CANCELLED
}
