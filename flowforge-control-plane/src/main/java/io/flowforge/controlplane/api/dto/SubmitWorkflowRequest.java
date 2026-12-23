package io.flowforge.controlplane.api.dto;

import io.flowforge.domain.model.JobSpec;
import io.flowforge.domain.model.PriorityTier;
import io.flowforge.domain.model.RetryPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.time.Duration;
import java.util.List;

/**
 * Request payload to submit a DAG workflow atomically.
 */
public record SubmitWorkflowRequest(
        @NotBlank String tenantId,
        @NotBlank String name,
        Integer version,
        @NotEmpty List<@Valid JobNodeRequest> jobs
) {
    public record JobNodeRequest(
            @NotBlank String key,
            @NotBlank String jobType,
            String queueName,
            PriorityTier priority,
            String payloadJson,
            List<String> dependsOnKeys,
            Integer maxAttempts,
            Long initialBackoffMs,
            Long maxBackoffMs,
            Double backoffMultiplier,
            Boolean fullJitter,
            Long timeoutMs,
            String concurrencyKey
    ) {
        public JobSpec toJobSpec() {
            RetryPolicy retry = new RetryPolicy(
                    maxAttempts == null ? 4 : maxAttempts,
                    Duration.ofMillis(initialBackoffMs == null ? 2_000L : initialBackoffMs),
                    Duration.ofMillis(maxBackoffMs == null ? 300_000L : maxBackoffMs),
                    backoffMultiplier == null ? 2.0 : backoffMultiplier,
                    fullJitter == null || fullJitter
            );
            return new JobSpec(
                    key,
                    jobType,
                    queueName,
                    priority,
                    payloadJson,
                    dependsOnKeys,
                    retry,
                    timeoutMs == null ? 60_000L : timeoutMs,
                    concurrencyKey
            );
        }
    }
}
