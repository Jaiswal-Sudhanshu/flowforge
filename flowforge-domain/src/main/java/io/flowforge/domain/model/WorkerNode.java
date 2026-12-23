package io.flowforge.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Autonomous worker process registered with the control plane.
 */
public record WorkerNode(
        String workerId,
        String hostname,
        int port,
        List<String> supportedJobTypes,
        List<String> queueAffinities,
        int maxConcurrency,
        int activeConcurrency,
        WorkerStatus status,
        Instant registeredAt,
        Instant lastHeartbeatAt,
        Instant updatedAt
) {
}
