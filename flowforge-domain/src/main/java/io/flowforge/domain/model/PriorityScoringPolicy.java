package io.flowforge.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Computes effective priority score incorporating wait-time aging to prevent starvation.
 * See docs/adr/0003-priority-scheduling-and-aging.md.
 */
public record PriorityScoringPolicy(double agingPointsPerSecond, double maxAgingBonus) {
    public PriorityScoringPolicy {
        if (agingPointsPerSecond < 0.0) {
            throw new IllegalArgumentException("agingPointsPerSecond cannot be negative");
        }
        if (maxAgingBonus < 0.0) {
            throw new IllegalArgumentException("maxAgingBonus cannot be negative");
        }
    }

    public static PriorityScoringPolicy defaults() {
        // 1 point per 10 seconds waited, capped at 40 so LOW (25) can climb to 65 (above fresh NORMAL=50)
        // without ever overriding CRITICAL (100).
        return new PriorityScoringPolicy(0.1, 40.0);
    }

    public double effectiveScore(PriorityTier tier, Instant enqueuedAt, Instant now) {
        Objects.requireNonNull(tier, "tier must not be null");
        Objects.requireNonNull(enqueuedAt, "enqueuedAt must not be null");
        Objects.requireNonNull(now, "now must not be null");

        long waitSeconds = Math.max(0L, Duration.between(enqueuedAt, now).toSeconds());
        double agingBonus = Math.min(maxAgingBonus, waitSeconds * agingPointsPerSecond);
        return tier.baseWeight() + agingBonus;
    }
}
