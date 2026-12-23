package io.flowforge.persistence;

import io.flowforge.domain.model.OutboxStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistence projection of a transactional outbox row.
 */
public record OutboxRecord(
        UUID id,
        String topic,
        String partitionKey,
        String eventType,
        int schemaVersion,
        String aggregateType,
        String aggregateId,
        String correlationId,
        Long fencingToken,
        String payloadJson,
        OutboxStatus status,
        int retryCount,
        String lastError,
        Instant createdAt,
        Instant publishedAt
) {
}
