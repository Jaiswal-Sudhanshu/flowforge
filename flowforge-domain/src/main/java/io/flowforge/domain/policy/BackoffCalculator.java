package io.flowforge.domain.policy;

import io.flowforge.domain.model.RetryPolicy;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Calculates exponential backoff delays with optional full jitter to prevent retry storms.
 * Formula: random(0, min(maxDelayMs, initialDelayMs * multiplier^(attempt - 1))).
 */
public final class BackoffCalculator {
    private final DoubleSupplier unitRandomSupplier;

    public BackoffCalculator() {
        this(() -> ThreadLocalRandom.current().nextDouble());
    }

    public BackoffCalculator(DoubleSupplier unitRandomSupplier) {
        this.unitRandomSupplier = Objects.requireNonNull(unitRandomSupplier, "unitRandomSupplier must not be null");
    }

    public Duration nextDelay(RetryPolicy policy, int failedAttemptNumber) {
        Objects.requireNonNull(policy, "policy must not be null");
        if (failedAttemptNumber < 1) {
            throw new IllegalArgumentException("failedAttemptNumber must be >= 1: " + failedAttemptNumber);
        }

        double initialMs = policy.initialDelay().toMillis();
        double maxMs = policy.maxDelay().toMillis();
        double rawMs = initialMs * Math.pow(policy.multiplier(), failedAttemptNumber - 1);
        long cappedMs = Double.isFinite(rawMs) ? Math.min(Math.round(rawMs), Math.round(maxMs)) : Math.round(maxMs);

        if (!policy.fullJitter()) {
            return Duration.ofMillis(Math.max(1L, cappedMs));
        }

        double sample = unitRandomSupplier.getAsDouble();
        double clamped = Math.max(0.0, Math.min(1.0, sample));
        long jitteredMs = Math.round(clamped * cappedMs);
        return Duration.ofMillis(Math.max(1L, jitteredMs));
    }
}
