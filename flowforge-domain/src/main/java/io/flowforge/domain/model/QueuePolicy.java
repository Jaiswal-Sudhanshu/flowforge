package io.flowforge.domain.model;

/**
 * Concurrency and default-priority policy configured per queue.
 */
public record QueuePolicy(
        String queueName,
        int maxGlobalConcurrency,
        int maxPerTenantConcurrency,
        PriorityTier defaultPriority
) {
}
