package io.flowforge.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Time-bounded exclusive lease held by a worker over a job with a monotonic fencing token.
 */
public record ExecutionLease(
        UUID id,
        UUID jobId,
        String workerId,
        long fencingToken,
        Instant acquiredAt,
        Instant expiresAt,
        Instant releasedAt
) {
    public boolean isExpiredAt(Instant now) {
        return releasedAt == null && !expiresAt.isAfter(now);
    }
}
