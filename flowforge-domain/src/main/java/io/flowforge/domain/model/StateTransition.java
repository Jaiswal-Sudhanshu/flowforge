package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only immutable audit entry for state transitions.
 */
public record StateTransition(
        UUID id,
        String entityType,
        String entityId,
        String fromState,
        String toState,
        String reason,
        String actor,
        String correlationId,
        Instant occurredAt
) {
}
