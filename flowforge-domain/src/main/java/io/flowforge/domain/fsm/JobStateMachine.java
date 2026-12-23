package io.flowforge.domain.fsm;

import io.flowforge.domain.exception.IllegalStateTransitionException;
import io.flowforge.domain.model.JobStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Authoritative finite-state machine enforcing legal {@link JobStatus} transitions.
 */
public final class JobStateMachine {
    private static final Map<JobStatus, Set<JobStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private JobStateMachine() {
    }

    private static Map<JobStatus, Set<JobStatus>> buildTransitions() {
        EnumMap<JobStatus, Set<JobStatus>> map = new EnumMap<>(JobStatus.class);
        map.put(JobStatus.BLOCKED, EnumSet.of(JobStatus.PENDING, JobStatus.CANCELLED));
        map.put(JobStatus.PENDING, EnumSet.of(JobStatus.DISPATCHED, JobStatus.CANCELLED));
        map.put(JobStatus.DISPATCHED, EnumSet.of(JobStatus.RUNNING, JobStatus.PENDING, JobStatus.CANCELLED));
        map.put(JobStatus.RUNNING, EnumSet.of(
                JobStatus.SUCCEEDED,
                JobStatus.RETRY_SCHEDULED,
                JobStatus.PENDING,
                JobStatus.DEAD_LETTERED,
                JobStatus.CANCELLED
        ));
        map.put(JobStatus.RETRY_SCHEDULED, EnumSet.of(JobStatus.PENDING, JobStatus.CANCELLED));
        map.put(JobStatus.DEAD_LETTERED, EnumSet.of(JobStatus.PENDING));
        map.put(JobStatus.SUCCEEDED, EnumSet.noneOf(JobStatus.class));
        map.put(JobStatus.CANCELLED, EnumSet.noneOf(JobStatus.class));
        return map;
    }

    public static boolean canTransition(JobStatus from, JobStatus to) {
        Objects.requireNonNull(from, "from status must not be null");
        Objects.requireNonNull(to, "to status must not be null");
        return ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertLegalTransition(JobStatus from, JobStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateTransitionException("Job", from.name(), to.name());
        }
    }

    public static Set<JobStatus> allowedFrom(JobStatus from) {
        return Set.copyOf(ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()));
    }
}
