package io.flowforge.domain.policy;

import io.flowforge.domain.model.RetryPolicy;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffCalculatorTest {

    @Test
    void computesDeterministicExponentialBackoffWithoutJitter() {
        RetryPolicy policy = new RetryPolicy(5, Duration.ofSeconds(1), Duration.ofSeconds(10), 2.0, false);
        BackoffCalculator calc = new BackoffCalculator();

        assertThat(calc.nextDelay(policy, 1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(calc.nextDelay(policy, 2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(calc.nextDelay(policy, 3)).isEqualTo(Duration.ofSeconds(4));
        assertThat(calc.nextDelay(policy, 4)).isEqualTo(Duration.ofSeconds(8));
        assertThat(calc.nextDelay(policy, 5)).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void appliesFullJitterWithinBoundedWindow() {
        RetryPolicy policy = new RetryPolicy(4, Duration.ofSeconds(2), Duration.ofSeconds(30), 2.0, true);
        BackoffCalculator midpoint = new BackoffCalculator(() -> 0.5);
        BackoffCalculator lowerBound = new BackoffCalculator(() -> 0.0);

        assertThat(midpoint.nextDelay(policy, 3)).isEqualTo(Duration.ofSeconds(4)); // 0.5 * 8000ms
        assertThat(lowerBound.nextDelay(policy, 3)).isEqualTo(Duration.ofMillis(1));
    }
}
