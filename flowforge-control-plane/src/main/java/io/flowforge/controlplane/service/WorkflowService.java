package io.flowforge.controlplane.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.controlplane.api.dto.SubmitWorkflowRequest;
import io.flowforge.controlplane.api.dto.WorkflowDetailResponse;
import io.flowforge.controlplane.config.FlowForgeMetrics;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.event.DomainEventEnvelope;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobSpec;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.OutboxStatus;
import io.flowforge.domain.model.StateTransition;
import io.flowforge.domain.model.Workflow;
import io.flowforge.domain.model.WorkflowStatus;
import io.flowforge.domain.policy.WorkflowDagValidator;
import io.flowforge.domain.policy.WorkflowStatusDeriver;
import io.flowforge.messaging.TopicNames;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.OutboxRecord;
import io.flowforge.persistence.OutboxRepository;
import io.flowforge.persistence.StateTransitionRepository;
import io.flowforge.persistence.WorkflowRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles idempotent DAG workflow submission, validation, queries, and derived status updates.
 */
@Service
public class WorkflowService {
    private final WorkflowRepository workflowRepository;
    private final JobRepository jobRepository;
    private final OutboxRepository outboxRepository;
    private final StateTransitionRepository transitionRepository;
    private final ObjectMapper objectMapper;
    private final EventStreamHub eventStreamHub;
    private final FlowForgeMetrics metrics;

    public WorkflowService(
            WorkflowRepository workflowRepository,
            JobRepository jobRepository,
            OutboxRepository outboxRepository,
            StateTransitionRepository transitionRepository,
            ObjectMapper objectMapper,
            EventStreamHub eventStreamHub,
            FlowForgeMetrics metrics
    ) {
        this.workflowRepository = workflowRepository;
        this.jobRepository = jobRepository;
        this.outboxRepository = outboxRepository;
        this.transitionRepository = transitionRepository;
        this.objectMapper = objectMapper;
        this.eventStreamHub = eventStreamHub;
        this.metrics = metrics;
    }

    @Transactional
    public WorkflowDetailResponse submit(SubmitWorkflowRequest request, String idempotencyKey, String correlationId) {
        String resolvedCorrelation = (correlationId == null || correlationId.isBlank())
                ? UUID.randomUUID().toString()
                : correlationId.trim();

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<Workflow> existing = workflowRepository.findByTenantAndIdempotencyKey(request.tenantId(), idempotencyKey.trim());
            if (existing.isPresent()) {
                return getDetail(existing.get().id());
            }
        }

        List<JobSpec> rawSpecs = request.jobs().stream()
                .map(SubmitWorkflowRequest.JobNodeRequest::toJobSpec)
                .toList();
        List<JobSpec> sortedSpecs = WorkflowDagValidator.validateAndSort(rawSpecs);

        Instant now = Instant.now();
        UUID workflowId = UUID.randomUUID();
        Workflow workflow = new Workflow(
                workflowId,
                request.tenantId(),
                request.name(),
                request.version() == null ? 1 : request.version(),
                (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim(),
                WorkflowStatus.PENDING,
                resolvedCorrelation,
                now,
                now
        );
        workflowRepository.insert(workflow);

        transitionRepository.append(new StateTransition(
                UUID.randomUUID(),
                "WORKFLOW",
                workflowId.toString(),
                null,
                WorkflowStatus.PENDING.name(),
                "Workflow submitted with %d jobs".formatted(sortedSpecs.size()),
                request.tenantId(),
                resolvedCorrelation,
                now
        ));

        Map<String, UUID> keyToJobId = new HashMap<>();
        for (JobSpec spec : sortedSpecs) {
            UUID jobId = UUID.randomUUID();
            keyToJobId.put(spec.key(), jobId);
            JobStatus initialStatus = spec.dependsOnKeys().isEmpty() ? JobStatus.PENDING : JobStatus.BLOCKED;

            Job job = new Job(
                    jobId,
                    workflowId,
                    request.tenantId(),
                    spec.key(),
                    spec.jobType(),
                    spec.queueName(),
                    spec.priority(),
                    initialStatus,
                    spec.payloadJson(),
                    null,
                    spec.concurrencyKey(),
                    0,
                    spec.retryPolicy().maxAttempts(),
                    spec.retryPolicy().initialDelay().toMillis(),
                    spec.retryPolicy().maxDelay().toMillis(),
                    spec.retryPolicy().multiplier(),
                    spec.retryPolicy().fullJitter(),
                    spec.timeoutMs(),
                    0L,
                    null,
                    null,
                    now,
                    null,
                    null,
                    null,
                    null,
                    now,
                    now
            );
            jobRepository.insert(job);

            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(),
                    "JOB",
                    jobId.toString(),
                    null,
                    initialStatus.name(),
                    initialStatus == JobStatus.PENDING ? "Root job ready for scheduling" : "Waiting on upstream dependencies",
                    request.tenantId(),
                    resolvedCorrelation,
                    now
            ));
        }

        for (JobSpec spec : sortedSpecs) {
            UUID jobId = keyToJobId.get(spec.key());
            for (String depKey : spec.dependsOnKeys()) {
                jobRepository.insertDependency(jobId, keyToJobId.get(depKey));
            }
        }

        String eventPayload = toJson(Map.of(
                "workflowId", workflowId.toString(),
                "name", workflow.name(),
                "tenantId", workflow.tenantId(),
                "jobCount", sortedSpecs.size()
        ));
        outboxRepository.insert(new OutboxRecord(
                UUID.randomUUID(),
                TopicNames.JOBS_LIFECYCLE,
                workflowId.toString(),
                "WorkflowSubmitted",
                DomainEventEnvelope.CURRENT_SCHEMA_VERSION,
                "WORKFLOW",
                workflowId.toString(),
                resolvedCorrelation,
                null,
                eventPayload,
                OutboxStatus.PENDING,
                0,
                null,
                now,
                null
        ));

        metrics.workflowSubmitted();
        eventStreamHub.publish("WorkflowSubmitted", "WORKFLOW", workflowId.toString(), resolvedCorrelation, null, eventPayload);

        return getDetail(workflowId);
    }

    public WorkflowDetailResponse getDetail(UUID workflowId) {
        Workflow workflow = workflowRepository.findById(workflowId)
                .orElseThrow(() -> new NoSuchElementException("Workflow not found: " + workflowId));
        return new WorkflowDetailResponse(
                workflow,
                jobRepository.findByWorkflowId(workflowId),
                jobRepository.findDependenciesByWorkflow(workflowId)
        );
    }

    public List<Workflow> listRecent(int limit, String tenantId) {
        return workflowRepository.findRecent(Math.min(Math.max(limit, 1), 200), tenantId);
    }

    @Transactional
    public void recomputeWorkflowStatus(UUID workflowId, Instant now) {
        Optional<Workflow> opt = workflowRepository.findById(workflowId);
        if (opt.isEmpty()) {
            return;
        }
        Workflow wf = opt.get();
        List<JobStatus> statuses = jobRepository.findStatusesByWorkflow(workflowId);
        WorkflowStatus derived = WorkflowStatusDeriver.derive(statuses);
        if (derived != wf.status()) {
            workflowRepository.updateStatus(workflowId, derived, now);
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(),
                    "WORKFLOW",
                    workflowId.toString(),
                    wf.status().name(),
                    derived.name(),
                    "Derived from member job statuses",
                    "control-plane",
                    wf.correlationId(),
                    now
            ));
            eventStreamHub.publish(
                    "WorkflowStatusChanged",
                    "WORKFLOW",
                    workflowId.toString(),
                    wf.correlationId(),
                    null,
                    toJson(Map.of("workflowId", workflowId.toString(), "from", wf.status().name(), "to", derived.name()))
            );
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
