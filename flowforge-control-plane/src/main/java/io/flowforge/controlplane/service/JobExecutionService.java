package io.flowforge.controlplane.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.controlplane.api.dto.JobDetailResponse;
import io.flowforge.controlplane.api.dto.ProtocolRequests;
import io.flowforge.controlplane.config.FlowForgeMetrics;
import io.flowforge.controlplane.config.FlowForgeProperties;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.event.DomainEventEnvelope;
import io.flowforge.domain.exception.FencingTokenMismatchException;
import io.flowforge.domain.fsm.JobStateMachine;
import io.flowforge.domain.model.AttemptOutcome;
import io.flowforge.domain.model.DeadLetterRecord;
import io.flowforge.domain.model.ExecutionLease;
import io.flowforge.domain.model.FailureClass;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobAttempt;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.OutboxStatus;
import io.flowforge.domain.model.StateTransition;
import io.flowforge.domain.policy.BackoffCalculator;
import io.flowforge.messaging.ConcurrencyGate;
import io.flowforge.messaging.TopicNames;
import io.flowforge.persistence.DeadLetterRepository;
import io.flowforge.persistence.ExecutionLeaseRepository;
import io.flowforge.persistence.JobAttemptRepository;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.OutboxRecord;
import io.flowforge.persistence.OutboxRepository;
import io.flowforge.persistence.StateTransitionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Coordinates fenced job claims, lease renewals, completions, exponential-backoff retries,
 * DLQ quarantining, cancellations, and downstream dependency unlocking.
 */
@Service
public class JobExecutionService {
    private final JobRepository jobRepository;
    private final JobAttemptRepository attemptRepository;
    private final ExecutionLeaseRepository leaseRepository;
    private final DeadLetterRepository deadLetterRepository;
    private final OutboxRepository outboxRepository;
    private final StateTransitionRepository transitionRepository;
    private final ConcurrencyGate concurrencyGate;
    private final BackoffCalculator backoffCalculator;
    private final WorkflowService workflowService;
    private final EventStreamHub eventStreamHub;
    private final FlowForgeMetrics metrics;
    private final FlowForgeProperties properties;
    private final ObjectMapper objectMapper;

    public JobExecutionService(
            JobRepository jobRepository,
            JobAttemptRepository attemptRepository,
            ExecutionLeaseRepository leaseRepository,
            DeadLetterRepository deadLetterRepository,
            OutboxRepository outboxRepository,
            StateTransitionRepository transitionRepository,
            ConcurrencyGate concurrencyGate,
            BackoffCalculator backoffCalculator,
            WorkflowService workflowService,
            EventStreamHub eventStreamHub,
            FlowForgeMetrics metrics,
            FlowForgeProperties properties,
            ObjectMapper objectMapper
    ) {
        this.jobRepository = jobRepository;
        this.attemptRepository = attemptRepository;
        this.leaseRepository = leaseRepository;
        this.deadLetterRepository = deadLetterRepository;
        this.outboxRepository = outboxRepository;
        this.transitionRepository = transitionRepository;
        this.concurrencyGate = concurrencyGate;
        this.backoffCalculator = backoffCalculator;
        this.workflowService = workflowService;
        this.eventStreamHub = eventStreamHub;
        this.metrics = metrics;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public JobDetailResponse getDetail(UUID jobId) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new NoSuchElementException("Job not found: " + jobId));
        return new JobDetailResponse(
                job,
                attemptRepository.findByJobId(jobId),
                transitionRepository.findByEntity("JOB", jobId.toString())
        );
    }

    public List<Job> listRecent(int limit, JobStatus status, String queueName) {
        return jobRepository.findRecent(Math.min(Math.max(limit, 1), 250), status, queueName);
    }

    @Transactional
    public Job claim(UUID jobId, ProtocolRequests.ClaimJobRequest request) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new NoSuchElementException("Job not found: " + jobId));

        Instant now = Instant.now();
        int updated = jobRepository.claimForExecution(jobId, request.fencingToken(), request.workerId(), now);
        if (updated == 0) {
            metrics.jobFencedOut();
            throw new FencingTokenMismatchException(jobId.toString(), request.fencingToken());
        }

        ExecutionLease lease = new ExecutionLease(
                UUID.randomUUID(),
                jobId,
                request.workerId(),
                request.fencingToken(),
                now,
                now.plus(properties.leaseDuration()),
                null
        );
        leaseRepository.acquire(lease);

        attemptRepository.insert(new JobAttempt(
                UUID.randomUUID(),
                jobId,
                job.attemptCount() + 1,
                request.workerId(),
                request.fencingToken(),
                AttemptOutcome.RUNNING,
                null,
                null,
                null,
                now,
                null
        ));

        appendTransition(jobId, JobStatus.DISPATCHED, JobStatus.RUNNING,
                "Claimed by worker " + request.workerId() + " with fencing token " + request.fencingToken(),
                request.workerId(), job.workflowId().toString(), now);

        workflowService.recomputeWorkflowStatus(job.workflowId(), now);
        eventStreamHub.publish("JobStarted", "JOB", jobId.toString(), job.workflowId().toString(),
                request.fencingToken(), toJson(Map.of("jobId", jobId.toString(), "workerId", request.workerId())));

        return jobRepository.findById(jobId).orElseThrow();
    }

    @Transactional
    public void renewLease(UUID jobId, String workerId, long fencingToken) {
        Instant newExpiry = Instant.now().plus(properties.leaseDuration());
        int renewed = leaseRepository.renew(jobId, workerId, fencingToken, newExpiry);
        if (renewed == 0) {
            metrics.jobFencedOut();
            throw new FencingTokenMismatchException(jobId.toString(), fencingToken);
        }
    }

    @Transactional
    public Job complete(UUID jobId, ProtocolRequests.CompleteJobRequest request) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new NoSuchElementException("Job not found: " + jobId));
        Instant now = Instant.now();

        int updated = jobRepository.markSucceeded(jobId, request.fencingToken(), request.resultJson(), now);
        if (updated == 0) {
            metrics.jobFencedOut();
            throw new FencingTokenMismatchException(jobId.toString(), request.fencingToken());
        }

        leaseRepository.release(jobId, request.fencingToken(), now);
        attemptRepository.completeLatestByFencingToken(
                jobId, request.fencingToken(), AttemptOutcome.SUCCEEDED, null, null, request.durationMs(), now
        );
        concurrencyGate.release(jobId, job.queueName(), job.tenantId());

        appendTransition(jobId, JobStatus.RUNNING, JobStatus.SUCCEEDED,
                "Completed successfully in " + request.durationMs() + "ms",
                request.workerId(), job.workflowId().toString(), now);

        String payload = toJson(Map.of(
                "jobId", jobId.toString(),
                "workerId", request.workerId(),
                "durationMs", request.durationMs()
        ));
        insertOutbox(TopicNames.JOBS_LIFECYCLE, jobId.toString(), "JobSucceeded", jobId, request.fencingToken(), payload, now);
        eventStreamHub.publish("JobSucceeded", "JOB", jobId.toString(), job.workflowId().toString(), request.fencingToken(), payload);

        List<Job> unblocked = jobRepository.findReadyDownstreamJobs(jobId);
        for (Job downstream : unblocked) {
            JobStateMachine.assertLegalTransition(JobStatus.BLOCKED, JobStatus.PENDING);
            jobRepository.unblockToPending(downstream.id(), now);
            appendTransition(downstream.id(), JobStatus.BLOCKED, JobStatus.PENDING,
                    "All upstream dependencies succeeded", "control-plane", downstream.workflowId().toString(), now);
        }

        workflowService.recomputeWorkflowStatus(job.workflowId(), now);
        metrics.jobSucceeded();
        return jobRepository.findById(jobId).orElseThrow();
    }

    @Transactional
    public Job fail(UUID jobId, ProtocolRequests.FailJobRequest request) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new NoSuchElementException("Job not found: " + jobId));
        Instant now = Instant.now();

        boolean exhausted = job.attemptCount() >= job.maxAttempts();
        boolean quarantine = request.failureClass() == FailureClass.TERMINAL || exhausted;

        if (quarantine) {
            int updated = jobRepository.markDeadLettered(jobId, request.fencingToken(), request.errorCode(), request.errorMessage(), now);
            if (updated == 0) {
                metrics.jobFencedOut();
                throw new FencingTokenMismatchException(jobId.toString(), request.fencingToken());
            }
            leaseRepository.release(jobId, request.fencingToken(), now);
            attemptRepository.completeLatestByFencingToken(
                    jobId, request.fencingToken(), AttemptOutcome.FAILED_TERMINAL,
                    request.errorCode(), request.errorMessage(), request.durationMs(), now
            );
            concurrencyGate.release(jobId, job.queueName(), job.tenantId());

            DeadLetterRecord dlqRecord = new DeadLetterRecord(
                    UUID.randomUUID(),
                    jobId,
                    job.workflowId(),
                    job.tenantId(),
                    job.jobType(),
                    job.queueName(),
                    job.payloadJson(),
                    request.failureClass(),
                    request.errorCode(),
                    request.errorMessage(),
                    job.attemptCount(),
                    0,
                    now,
                    null,
                    null
            );
            deadLetterRepository.insert(dlqRecord);

            String reason = request.failureClass() == FailureClass.TERMINAL
                    ? "Terminal poison-pill failure: " + request.errorCode()
                    : "Retry budget exhausted after " + job.attemptCount() + " attempts: " + request.errorCode();
            appendTransition(jobId, JobStatus.RUNNING, JobStatus.DEAD_LETTERED, reason,
                    request.workerId(), job.workflowId().toString(), now);

            String payload = toJson(Map.of(
                    "jobId", jobId.toString(),
                    "dlqId", dlqRecord.id().toString(),
                    "errorCode", request.errorCode(),
                    "failureClass", request.failureClass().name()
            ));
            insertOutbox(TopicNames.DLQ, jobId.toString(), "JobDeadLettered", jobId, request.fencingToken(), payload, now);
            eventStreamHub.publish("JobDeadLettered", "JOB", jobId.toString(), job.workflowId().toString(),
                    request.fencingToken(), payload);
            metrics.jobDeadLettered();
        } else {
            Duration delay = backoffCalculator.nextDelay(job.retryPolicy(), Math.max(1, job.attemptCount()));
            Instant nextRetryAt = now.plus(delay);
            int updated = jobRepository.markRetryScheduled(
                    jobId, request.fencingToken(), nextRetryAt, request.errorCode(), request.errorMessage(), now
            );
            if (updated == 0) {
                metrics.jobFencedOut();
                throw new FencingTokenMismatchException(jobId.toString(), request.fencingToken());
            }
            leaseRepository.release(jobId, request.fencingToken(), now);
            attemptRepository.completeLatestByFencingToken(
                    jobId, request.fencingToken(), AttemptOutcome.FAILED_TRANSIENT,
                    request.errorCode(), request.errorMessage(), request.durationMs(), now
            );
            concurrencyGate.release(jobId, job.queueName(), job.tenantId());

            appendTransition(jobId, JobStatus.RUNNING, JobStatus.RETRY_SCHEDULED,
                    "Transient failure (%s). Backoff %dms until %s".formatted(request.errorCode(), delay.toMillis(), nextRetryAt),
                    request.workerId(), job.workflowId().toString(), now);

            String payload = toJson(Map.of(
                    "jobId", jobId.toString(),
                    "errorCode", request.errorCode(),
                    "backoffMs", delay.toMillis(),
                    "nextRetryAt", nextRetryAt.toString()
            ));
            insertOutbox(TopicNames.JOBS_LIFECYCLE, jobId.toString(), "JobRetryScheduled", jobId, request.fencingToken(), payload, now);
            eventStreamHub.publish("JobRetryScheduled", "JOB", jobId.toString(), job.workflowId().toString(),
                    request.fencingToken(), payload);
            metrics.jobRetryScheduled();
        }

        workflowService.recomputeWorkflowStatus(job.workflowId(), now);
        return jobRepository.findById(jobId).orElseThrow();
    }

    @Transactional
    public Job cancel(UUID jobId, String actor) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new NoSuchElementException("Job not found: " + jobId));
        if (job.status().isTerminal()) {
            return job;
        }
        Instant now = Instant.now();
        int updated = jobRepository.cancelJob(jobId, now);
        if (updated > 0) {
            if (job.fencingToken() > 0) {
                leaseRepository.release(jobId, job.fencingToken(), now);
            }
            if (job.status().occupiesConcurrencySlot()) {
                concurrencyGate.release(jobId, job.queueName(), job.tenantId());
            }
            appendTransition(jobId, job.status(), JobStatus.CANCELLED, "Cancelled by operator",
                    actor == null ? "operator" : actor, job.workflowId().toString(), now);
            eventStreamHub.publish("JobCancelled", "JOB", jobId.toString(), job.workflowId().toString(),
                    job.fencingToken(), toJson(Map.of("jobId", jobId.toString())));
            workflowService.recomputeWorkflowStatus(job.workflowId(), now);
        }
        return jobRepository.findById(jobId).orElseThrow();
    }

    private void appendTransition(
            UUID jobId,
            JobStatus from,
            JobStatus to,
            String reason,
            String actor,
            String correlationId,
            Instant now
    ) {
        transitionRepository.append(new StateTransition(
                UUID.randomUUID(),
                "JOB",
                jobId.toString(),
                from.name(),
                to.name(),
                reason,
                actor,
                correlationId,
                now
        ));
    }

    private void insertOutbox(
            String topic,
            String partitionKey,
            String eventType,
            UUID jobId,
            Long fencingToken,
            String payloadJson,
            Instant now
    ) {
        outboxRepository.insert(new OutboxRecord(
                UUID.randomUUID(),
                topic,
                partitionKey,
                eventType,
                DomainEventEnvelope.CURRENT_SCHEMA_VERSION,
                "JOB",
                jobId.toString(),
                jobId.toString(),
                fencingToken,
                payloadJson,
                OutboxStatus.PENDING,
                0,
                null,
                now,
                null
        ));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
