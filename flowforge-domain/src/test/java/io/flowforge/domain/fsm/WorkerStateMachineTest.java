package io.flowforge.domain.fsm;

import io.flowforge.domain.exception.IllegalStateTransitionException;
import io.flowforge.domain.model.WorkerStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkerStateMachineTest {

    @Test
    void allowsExpectedLivenessTransitions() {
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.REGISTERING, WorkerStatus.HEALTHY)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.HEALTHY, WorkerStatus.SUSPECT)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.SUSPECT, WorkerStatus.HEALTHY)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.SUSPECT, WorkerStatus.DEAD)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.HEALTHY, WorkerStatus.DRAINING)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.DRAINING, WorkerStatus.DEAD)).isTrue();
        assertThat(WorkerStateMachine.canTransition(WorkerStatus.DEAD, WorkerStatus.HEALTHY)).isTrue();
    }

    @Test
    void rejectsIllegalTransitionFromDrainingToHealthy() {
        assertThatThrownBy(() -> WorkerStateMachine.assertLegalTransition(WorkerStatus.DRAINING, WorkerStatus.HEALTHY))
                .isInstanceOf(IllegalStateTransitionException.class);
    }
}
