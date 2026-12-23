package io.flowforge.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Job node specification used for DAG validation and workflow submission.
 */
public record JobSpec(
        String key,
        String jobType,
        String queueName,
        PriorityTier priority,
        String payloadJson,
        List<String> dependsOnKeys,
        RetryPolicy retryPolicy,
        long timeoutMs,
        String concurrencyKey
) {
    public JobSpec {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Job key must not be blank");
        }
        if (jobType == null || jobType.isBlank()) {
            throw new IllegalArgumentException("jobType must not be blank");
        }
        queueName = (queueName == null || queueName.isBlank()) ? "default" : queueName.trim();
        priority = Objects.requireNonNullElse(priority, PriorityTier.NORMAL);
        payloadJson = (payloadJson == null || payloadJson.isBlank()) ? "{}" : payloadJson;
        dependsOnKeys = (dependsOnKeys == null) ? List.of() : List.copyOf(dependsOnKeys);
        retryPolicy = Objects.requireNonNullElseGet(retryPolicy, RetryPolicy::standard);
        if (timeoutMs <= 0L) {
            throw new IllegalArgumentException("timeoutMs must be positive: " + timeoutMs);
        }
    }
}
