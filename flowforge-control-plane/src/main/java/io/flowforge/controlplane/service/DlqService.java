package io.flowforge.controlplane.service;

import io.flowforge.controlplane.config.FlowForgeMetrics;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.model.DeadLetterRecord;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.StateTransition;
import io.flowforge.persistence.DeadLetterRepository;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.StateTransitionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Inspects and replays quarantined dead-letter jobs cleanly back into PENDING state.
 */
@Service
public class DlqService {
    private final DeadLetterRepository deadLetterRepository;
    private final JobRepository jobRepository;
    private final StateTransitionRepository transitionRepository;
    private final WorkflowService workflowService;
    private final EventStreamHub eventStreamHub;
    private final FlowForgeMetrics metrics;

    public DlqService(
            DeadLetterRepository deadLetterRepository,
            JobRepository jobRepository,
            StateTransitionRepository transitionRepository,
            WorkflowService workflowService,
            EventStreamHub eventStreamHub,
            FlowForgeMetrics metrics
    ) {
        this.deadLetterRepository = deadLetterRepository;
        this.jobRepository = jobRepository;
        this.transitionRepository = transitionRepository;
        this.workflowService = workflowService;
        this.eventStreamHub = eventStreamHub;
        this.metrics = metrics;
    }

    public List<DeadLetterRecord> listRecent(int limit) {
        return deadLetterRepository.findRecent(Math.min(Math.max(limit, 1), 200));
    }

    @Transactional
    public Job replay(UUID dlqId, String actor) {
        DeadLetterRecord record = deadLetterRepository.findById(dlqId)
                .orElseThrow(() -> new NoSuchElementException("DLQ record not found: " + dlqId));
        Instant now = Instant.now();
        String operator = (actor == null || actor.isBlank()) ? "operator" : actor.trim();

        int updated = jobRepository.replayDeadLettered(record.jobId(), now);
        if (updated == 0) {
            throw new IllegalStateException("Job is no longer in DEAD_LETTERED state: " + record.jobId());
        }

        deadLetterRepository.markReplayed(dlqId, operator, now);
        transitionRepository.append(new StateTransition(
                UUID.randomUUID(),
                "JOB",
                record.jobId().toString(),
                JobStatus.DEAD_LETTERED.name(),
                JobStatus.PENDING.name(),
                "Manual DLQ replay by " + operator,
                operator,
                record.workflowId().toString(),
                now
        ));

        workflowService.recomputeWorkflowStatus(record.workflowId(), now);
        eventStreamHub.publish("DlqReplayed", "JOB", record.jobId().toString(), record.workflowId().toString(),
                null, "{\"jobId\":\"%s\",\"dlqId\":\"%s\"}".formatted(record.jobId(), dlqId));
        metrics.dlqReplayed();

        return jobRepository.findById(record.jobId()).orElseThrow();
    }
}
