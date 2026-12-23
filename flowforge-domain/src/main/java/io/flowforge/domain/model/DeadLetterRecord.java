package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable quarantine entry for poison-pill or retry-exhausted jobs.
 */
public record DeadLetterRecord(
        UUID id,
        UUID jobId,
        UUID workflowId,
        String tenantId,
        String jobType,
        String queueName,
        String payloadJson,
        FailureClass failureClass,
        String errorCode,
        String errorMessage,
        int totalAttempts,
        int replayCount,
        Instant quarantinedAt,
        Instant replayedAt,
        String replayedBy
) {
}
