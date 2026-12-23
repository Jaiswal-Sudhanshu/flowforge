package io.flowforge.domain.fsm;

import io.flowforge.domain.exception.IllegalStateTransitionException;
import io.flowforge.domain.model.WorkerStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Authoritative finite-state machine enforcing legal {@link WorkerStatus} transitions.
 */
public final class WorkerStateMachine {
    private static final Map<WorkerStatus, Set<WorkerStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private WorkerStateMachine() {
    }

    private static Map<WorkerStatus, Set<WorkerStatus>> buildTransitions() {
        EnumMap<WorkerStatus, Set<WorkerStatus>> map = new EnumMap<>(WorkerStatus.class);
        map.put(WorkerStatus.REGISTERING, EnumSet.of(WorkerStatus.HEALTHY, WorkerStatus.DEAD));
        map.put(WorkerStatus.HEALTHY, EnumSet.of(WorkerStatus.HEALTHY, WorkerStatus.SUSPECT, WorkerStatus.DRAINING, WorkerStatus.DEAD));
        map.put(WorkerStatus.SUSPECT, EnumSet.of(WorkerStatus.HEALTHY, WorkerStatus.DRAINING, WorkerStatus.DEAD));
        map.put(WorkerStatus.DRAINING, EnumSet.of(WorkerStatus.DRAINING, WorkerStatus.DEAD));
        map.put(WorkerStatus.DEAD, EnumSet.of(WorkerStatus.HEALTHY));
        return map;
    }

    public static boolean canTransition(WorkerStatus from, WorkerStatus to) {
        Objects.requireNonNull(from, "from status must not be null");
        Objects.requireNonNull(to, "to status must not be null");
        return ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertLegalTransition(WorkerStatus from, WorkerStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Worker", from.name(), to.name());
        }
    }
}
