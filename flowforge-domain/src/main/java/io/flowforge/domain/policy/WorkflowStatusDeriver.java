package io.flowforge.domain.policy;

import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.WorkflowStatus;

import java.util.Collection;

/**
 * Derives aggregate {@link WorkflowStatus} purely from the states of its member jobs.
 */
public final class WorkflowStatusDeriver {
    private WorkflowStatusDeriver() {
    }

    public static WorkflowStatus derive(Collection<JobStatus> jobStatuses) {
        if (jobStatuses == null || jobStatuses.isEmpty()) {
            return WorkflowStatus.PENDING;
        }

        int total = jobStatuses.size();
        int succeeded = 0;
        int deadLettered = 0;
        int cancelled = 0;
        int active = 0;
        int pendingOrBlocked = 0;

        for (JobStatus status : jobStatuses) {
            switch (status) {
                case SUCCEEDED -> succeeded++;
                case DEAD_LETTERED -> deadLettered++;
                case CANCELLED -> cancelled++;
                case DISPATCHED, RUNNING, RETRY_SCHEDULED -> active++;
                case BLOCKED, PENDING -> pendingOrBlocked++;
            }
        }

        if (succeeded == total) {
            return WorkflowStatus.COMPLETED;
        }
        if (cancelled == total) {
            return WorkflowStatus.CANCELLED;
        }
        if (active > 0) {
            return WorkflowStatus.RUNNING;
        }
        if (deadLettered > 0 && pendingOrBlocked == 0) {
            return succeeded > 0 ? WorkflowStatus.PARTIALLY_FAILED : WorkflowStatus.FAILED;
        }
        if (succeeded + cancelled == total && cancelled > 0) {
            return WorkflowStatus.PARTIALLY_FAILED;
        }
        if (succeeded > 0 || deadLettered > 0) {
            return WorkflowStatus.RUNNING;
        }
        return WorkflowStatus.PENDING;
    }
}
