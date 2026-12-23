package io.flowforge.domain.model;

import java.time.Duration;
import java.util.Objects;

/**
 * Declarative retry policy governing transient failure backoff behavior.
 */
public record RetryPolicy(
        int maxAttempts,
        Duration initialDelay,
        Duration maxDelay,
        double multiplier,
        boolean fullJitter
) {
    public RetryPolicy {
        if (maxAttempts < 1 || maxAttempts > 25) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 25: " + maxAttempts);
        }
        Objects.requireNonNull(initialDelay, "initialDelay must not be null");
        Objects.requireNonNull(maxDelay, "maxDelay must not be null");
        if (initialDelay.isZero() || initialDelay.isNegative()) {
            throw new IllegalArgumentException("initialDelay must be positive");
        }
        if (maxDelay.compareTo(initialDelay) < 0) {
            throw new IllegalArgumentException("maxDelay must be >= initialDelay");
        }
        if (multiplier < 1.0 || multiplier > 10.0) {
            throw new IllegalArgumentException("multiplier must be between 1.0 and 10.0: " + multiplier);
        }
    }

    public static RetryPolicy standard() {
        return new RetryPolicy(
                4,
                Duration.ofSeconds(2),
                Duration.ofMinutes(5),
                2.0,
                true
        );
    }

    public static RetryPolicy noRetry() {
        return new RetryPolicy(
                1,
                Duration.ofMillis(100),
                Duration.ofMillis(100),
                1.0,
                false
        );
    }
}
