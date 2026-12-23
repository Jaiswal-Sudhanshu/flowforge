package io.flowforge.controlplane.api.dto;

import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.QueuePolicy;
import io.flowforge.domain.model.WorkerNode;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Consolidated cluster telemetry snapshot returned by /api/v1/cluster/overview.
 */
public record ClusterOverviewResponse(
        Instant generatedAt,
        Map<JobStatus, Long> jobCounts,
        long pendingOutboxCount,
        long dlqCount,
        int totalWorkers,
        int healthyWorkers,
        int suspectWorkers,
        int drainingWorkers,
        int deadWorkers,
        int totalCapacity,
        int activeCapacity,
        List<WorkerNode> workers,
        List<QueuePolicy> queues
) {
}
