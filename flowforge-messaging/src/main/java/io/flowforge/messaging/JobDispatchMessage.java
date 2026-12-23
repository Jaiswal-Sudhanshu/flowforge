package io.flowforge.messaging;

import io.flowforge.domain.model.PriorityTier;

import java.time.Instant;
import java.util.UUID;

/**
 * Wire payload published to priority-tiered Kafka dispatch topics.
 */
public record JobDispatchMessage(
        UUID jobId,
        UUID workflowId,
        String tenantId,
        String jobType,
        String queueName,
        PriorityTier priority,
        long fencingToken,
        long timeoutMs,
        String concurrencyKey,
        String correlationId,
        Instant dispatchedAt
) {
}
