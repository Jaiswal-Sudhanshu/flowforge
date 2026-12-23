package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Atomic schedulable unit of work inside a {@link Workflow}.
 */
public record Job(
        UUID id,
        UUID workflowId,
        String tenantId,
        String jobKey,
        String jobType,
        String queueName,
        PriorityTier priority,
        JobStatus status,
        String payloadJson,
        String resultJson,
        String concurrencyKey,
        int attemptCount,
        int maxAttempts,
        long initialBackoffMs,
        long maxBackoffMs,
        double backoffMultiplier,
        boolean fullJitter,
        long timeoutMs,
        long fencingToken,
        String assignedWorkerId,
        Instant nextRetryAt,
        Instant enqueuedAt,
        Instant startedAt,
        Instant completedAt,
        String lastErrorCode,
        String lastErrorMessage,
        Instant createdAt,
        Instant updatedAt
) {
    public RetryPolicy retryPolicy() {
        return new RetryPolicy(
                maxAttempts,
                java.time.Duration.ofMillis(initialBackoffMs),
                java.time.Duration.ofMillis(maxBackoffMs),
                backoffMultiplier,
                fullJitter
        );
    }
}
