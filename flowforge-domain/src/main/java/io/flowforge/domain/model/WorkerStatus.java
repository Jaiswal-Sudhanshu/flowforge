package io.flowforge.domain.model;

/**
 * Liveness states for a registered worker node.
 */
public enum WorkerStatus {
    REGISTERING,
    HEALTHY,
    SUSPECT,
    DRAINING,
    DEAD;

    public boolean canAcceptWork() {
        return this == HEALTHY;
    }
}
