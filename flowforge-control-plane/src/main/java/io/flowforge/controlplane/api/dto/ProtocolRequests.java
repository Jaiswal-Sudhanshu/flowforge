package io.flowforge.controlplane.api.dto;

import io.flowforge.domain.model.FailureClass;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Worker registration, heartbeat, and fenced execution callback DTOs.
 */
public final class ProtocolRequests {
    private ProtocolRequests() {
    }

    public record WorkerRegisterRequest(
            @NotBlank String workerId,
            @NotBlank String hostname,
            @Min(1) int port,
            List<String> supportedJobTypes,
            List<String> queueAffinities,
            @Min(1) int maxConcurrency
    ) {
    }

    public record WorkerHeartbeatRequest(
            @Min(0) int activeConcurrency,
            boolean draining
    ) {
    }

    public record ClaimJobRequest(
            @NotBlank String workerId,
            long fencingToken
    ) {
    }

    public record CompleteJobRequest(
            @NotBlank String workerId,
            long fencingToken,
            String resultJson,
            long durationMs
    ) {
    }

    public record FailJobRequest(
            @NotBlank String workerId,
            long fencingToken,
            @NotNull FailureClass failureClass,
            @NotBlank String errorCode,
            String errorMessage,
            long durationMs
    ) {
    }

    public record ReplayDlqRequest(
            String actor
    ) {
    }
}
