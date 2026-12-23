package io.flowforge.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.domain.event.DomainEventEnvelope;
import io.flowforge.persistence.OutboxRecord;
import io.flowforge.persistence.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes committed PostgreSQL outbox rows to Apache Kafka asynchronously with idempotent semantics.
 * See docs/adr/0001-transactional-outbox-and-kafka.md.
 */
@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int DEFAULT_BATCH_SIZE = 50;
    private static final int MAX_RETRIES = 10;

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public OutboxRelay(
            OutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper
    ) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public int relayBatch() {
        List<OutboxRecord> pending = outboxRepository.lockNextPendingBatch(DEFAULT_BATCH_SIZE);
        int publishedCount = 0;

        for (OutboxRecord record : pending) {
            try {
                DomainEventEnvelope envelope = new DomainEventEnvelope(
                        record.id(),
                        record.eventType(),
                        record.schemaVersion(),
                        record.aggregateType(),
                        record.aggregateId(),
                        record.correlationId(),
                        record.fencingToken(),
                        record.createdAt(),
                        record.payloadJson()
                );
                String wireJson = objectMapper.writeValueAsString(envelope);
                kafkaTemplate.send(record.topic(), record.partitionKey(), wireJson).get(5, TimeUnit.SECONDS);
                outboxRepository.markPublished(record.id(), Instant.now());
                publishedCount++;
            } catch (JsonProcessingException ex) {
                log.error("Non-retryable serialization error for outbox event {}", record.id(), ex);
                outboxRepository.markFailure(record.id(), ex.getMessage(), 1);
            } catch (Exception ex) {
                log.warn("Failed to relay outbox event {} to topic {}: {}", record.id(), record.topic(), ex.getMessage());
                outboxRepository.markFailure(record.id(), ex.getMessage(), MAX_RETRIES);
            }
        }
        return publishedCount;
    }
}
