package io.flowforge.domain.policy;

import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.PriorityScoringPolicy;
import io.flowforge.domain.model.PriorityTier;
import io.flowforge.domain.model.WorkflowStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PriorityAndStatusPolicyTest {

    @Test
    void agingPreventsLowStarvationWithoutOverridingCritical() {
        PriorityScoringPolicy policy = PriorityScoringPolicy.defaults();
        Instant now = Instant.parse("2026-12-23T00:00:00Z");

        double freshNormal = policy.effectiveScore(PriorityTier.NORMAL, now, now);
        double agedLow = policy.effectiveScore(PriorityTier.LOW, now.minus(Duration.ofMinutes(15)), now);
        double freshCritical = policy.effectiveScore(PriorityTier.CRITICAL, now, now);

        assertThat(agedLow).isEqualTo(65.0);
        assertThat(agedLow).isGreaterThan(freshNormal);
        assertThat(agedLow).isLessThan(freshCritical);
    }

    @Test
    void derivesWorkflowStatusFromMemberJobs() {
        assertThat(WorkflowStatusDeriver.derive(List.of(JobStatus.SUCCEEDED, JobStatus.SUCCEEDED)))
                .isEqualTo(WorkflowStatus.COMPLETED);
        assertThat(WorkflowStatusDeriver.derive(List.of(JobStatus.SUCCEEDED, JobStatus.DEAD_LETTERED)))
                .isEqualTo(WorkflowStatus.PARTIALLY_FAILED);
        assertThat(WorkflowStatusDeriver.derive(List.of(JobStatus.DEAD_LETTERED, JobStatus.DEAD_LETTERED)))
                .isEqualTo(WorkflowStatus.FAILED);
        assertThat(WorkflowStatusDeriver.derive(List.of(JobStatus.SUCCEEDED, JobStatus.RUNNING, JobStatus.BLOCKED)))
                .isEqualTo(WorkflowStatus.RUNNING);
        assertThat(WorkflowStatusDeriver.derive(List.of(JobStatus.PENDING, JobStatus.BLOCKED)))
                .isEqualTo(WorkflowStatus.PENDING);
    }
}
