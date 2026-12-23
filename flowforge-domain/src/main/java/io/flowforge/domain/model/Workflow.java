package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Aggregate root representing a DAG of interdependent jobs submitted as one unit of work.
 */
public record Workflow(
        UUID id,
        String tenantId,
        String name,
        int version,
        String idempotencyKey,
        WorkflowStatus status,
        String correlationId,
        Instant createdAt,
        Instant updatedAt
) {
}
