package io.flowforge.domain.model;

/**
 * Canonical lifecycle states for a {@code Job} as defined in docs/domain-ontology.md.
 */
public enum JobStatus {
    BLOCKED,
    PENDING,
    DISPATCHED,
    RUNNING,
    RETRY_SCHEDULED,
    SUCCEEDED,
    DEAD_LETTERED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == CANCELLED;
    }

    public boolean occupiesConcurrencySlot() {
        return this == DISPATCHED || this == RUNNING;
    }
}
