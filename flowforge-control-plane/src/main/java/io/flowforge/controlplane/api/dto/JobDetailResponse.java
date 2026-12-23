package io.flowforge.controlplane.api.dto;

import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobAttempt;
import io.flowforge.domain.model.StateTransition;

import java.util.List;

/**
 * Complete job inspection response including execution attempts and audit trail.
 */
public record JobDetailResponse(
        Job job,
        List<JobAttempt> attempts,
        List<StateTransition> transitions
) {
}
