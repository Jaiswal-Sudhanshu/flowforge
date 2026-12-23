package io.flowforge.domain.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Canonical Kafka and SSE event envelope defined in docs/domain-ontology.md.
 */
public record DomainEventEnvelope(
        UUID eventId,
        String eventType,
        int schemaVersion,
        String aggregateType,
        String aggregateId,
        String correlationId,
        Long fencingToken,
        Instant occurredAt,
        String payloadJson
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
}
