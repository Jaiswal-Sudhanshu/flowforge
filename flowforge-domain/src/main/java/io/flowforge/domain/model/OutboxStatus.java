package io.flowforge.domain.model;

/**
 * Delivery state for transactional outbox rows.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
