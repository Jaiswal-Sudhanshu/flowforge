package io.flowforge.domain.fsm;

import io.flowforge.domain.exception.IllegalStateTransitionException;
import io.flowforge.domain.model.JobStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobStateMachineTest {

    @Test
    void allowsHappyPathLifecycle() {
        assertThat(JobStateMachine.canTransition(JobStatus.BLOCKED, JobStatus.PENDING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.PENDING, JobStatus.DISPATCHED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.DISPATCHED, JobStatus.RUNNING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.SUCCEEDED)).isTrue();
    }

    @Test
    void allowsRetryRequeueAndManualDlqReplay() {
        assertThat(JobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.RETRY_SCHEDULED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.RETRY_SCHEDULED, JobStatus.PENDING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.PENDING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.DISPATCHED, JobStatus.PENDING)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.RUNNING, JobStatus.DEAD_LETTERED)).isTrue();
        assertThat(JobStateMachine.canTransition(JobStatus.DEAD_LETTERED, JobStatus.PENDING)).isTrue();
    }

    @Test
    void rejectsTransitionsFromTerminalStates() {
        for (JobStatus target : JobStatus.values()) {
            assertThat(JobStateMachine.canTransition(JobStatus.SUCCEEDED, target)).isFalse();
            assertThat(JobStateMachine.canTransition(JobStatus.CANCELLED, target)).isFalse();
        }
    }

    @Test
    void rejectsIllegalSkippingStates() {
        assertThatThrownBy(() -> JobStateMachine.assertLegalTransition(JobStatus.PENDING, JobStatus.SUCCEEDED))
                .isInstanceOf(IllegalStateTransitionException.class)
                .hasMessageContaining("PENDING -> SUCCEEDED");
        assertThatThrownBy(() -> JobStateMachine.assertLegalTransition(JobStatus.BLOCKED, JobStatus.RUNNING))
                .isInstanceOf(IllegalStateTransitionException.class);
    }
}
