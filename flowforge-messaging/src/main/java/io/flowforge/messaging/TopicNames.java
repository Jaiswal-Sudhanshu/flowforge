package io.flowforge.messaging;

import io.flowforge.domain.model.PriorityTier;

import java.util.List;

/**
 * Canonical Kafka topic names defined in docs/domain-ontology.md.
 */
public final class TopicNames {
    public static final String JOBS_CRITICAL = PriorityTier.CRITICAL.kafkaTopic();
    public static final String JOBS_HIGH = PriorityTier.HIGH.kafkaTopic();
    public static final String JOBS_NORMAL = PriorityTier.NORMAL.kafkaTopic();
    public static final String JOBS_LOW = PriorityTier.LOW.kafkaTopic();
    public static final String JOBS_LIFECYCLE = "flowforge.jobs.lifecycle";
    public static final String WORKER_EVENTS = "flowforge.workers.events";
    public static final String DLQ = "flowforge.dlq";

    public static final List<String> ALL_TOPICS = List.of(
            JOBS_CRITICAL,
            JOBS_HIGH,
            JOBS_NORMAL,
            JOBS_LOW,
            JOBS_LIFECYCLE,
            WORKER_EVENTS,
            DLQ
    );

    private TopicNames() {
    }
}
