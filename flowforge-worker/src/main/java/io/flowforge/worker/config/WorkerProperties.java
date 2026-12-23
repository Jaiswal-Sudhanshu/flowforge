package io.flowforge.worker.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Strongly typed worker runtime configuration.
 */
@ConfigurationProperties(prefix = "flowforge.worker")
public record WorkerProperties(
        String workerId,
        String hostname,
        int port,
        String controlPlaneUrl,
        int maxConcurrency,
        long heartbeatIntervalMs,
        long leaseRenewIntervalMs,
        long drainTimeoutMs,
        boolean kafkaEnabled,
        List<String> supportedJobTypes,
        List<String> queueAffinities
) {
    public WorkerProperties {
        workerId = (workerId == null || workerId.isBlank()) ? "worker-node-01" : workerId;
        hostname = (hostname == null || hostname.isBlank()) ? "localhost" : hostname;
        port = port <= 0 ? 8081 : port;
        controlPlaneUrl = (controlPlaneUrl == null || controlPlaneUrl.isBlank()) ? "http://localhost:8080" : controlPlaneUrl;
        maxConcurrency = maxConcurrency <= 0 ? 4 : maxConcurrency;
        drainTimeoutMs = drainTimeoutMs <= 0 ? 15_000L : drainTimeoutMs;
        supportedJobTypes = supportedJobTypes == null ? List.of("*") : List.copyOf(supportedJobTypes);
        queueAffinities = queueAffinities == null ? List.of("default") : List.copyOf(queueAffinities);
    }
}
