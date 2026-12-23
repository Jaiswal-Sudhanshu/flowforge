package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable record of a single concrete execution attempt for a {@link Job}.
 */
public record JobAttempt(
        UUID id,
        UUID jobId,
        int attemptNumber,
        String workerId,
        long fencingToken,
        AttemptOutcome outcome,
        String errorCode,
        String errorMessage,
        Long durationMs,
        Instant startedAt,
        Instant finishedAt
) {
}
