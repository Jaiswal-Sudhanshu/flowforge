package io.flowforge.domain.model;

/**
 * Derived aggregate lifecycle states for a {@code Workflow}.
 */
public enum WorkflowStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    PARTIALLY_FAILED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == PARTIALLY_FAILED || this == FAILED || this == CANCELLED;
    }
}
