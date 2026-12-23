package io.flowforge.controlplane.api.dto;

import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.Workflow;
import io.flowforge.persistence.JobRepository;

import java.util.List;

/**
 * Detailed workflow projection including jobs and DAG dependency edges.
 */
public record WorkflowDetailResponse(
        Workflow workflow,
        List<Job> jobs,
        List<JobRepository.JobDependencyEdge> edges
) {
}
