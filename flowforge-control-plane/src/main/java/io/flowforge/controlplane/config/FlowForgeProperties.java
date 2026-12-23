package io.flowforge.controlplane.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Strongly typed operational properties for FlowForge control plane loops.
 */
@ConfigurationProperties(prefix = "flowforge")
public record FlowForgeProperties(
        Duration leaseDuration,
        Duration workerSuspectAfter,
        Duration workerDeadAfter,
        long schedulerIntervalMs,
        long retryPromoterIntervalMs,
        long outboxRelayIntervalMs,
        long reaperIntervalMs,
        long reconcileIntervalMs,
        int schedulerBatchSize,
        List<String> corsAllowedOrigins
) {
    public FlowForgeProperties {
        leaseDuration = leaseDuration == null ? Duration.ofSeconds(30) : leaseDuration;
        workerSuspectAfter = workerSuspectAfter == null ? Duration.ofSeconds(15) : workerSuspectAfter;
        workerDeadAfter = workerDeadAfter == null ? Duration.ofSeconds(35) : workerDeadAfter;
        schedulerBatchSize = schedulerBatchSize <= 0 ? 32 : schedulerBatchSize;
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of("http://localhost:5173") : List.copyOf(corsAllowedOrigins);
    }
}
