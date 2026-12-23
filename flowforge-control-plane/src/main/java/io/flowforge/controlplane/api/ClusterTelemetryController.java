package io.flowforge.controlplane.api;

import io.flowforge.controlplane.api.dto.ClusterOverviewResponse;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.event.DomainEventEnvelope;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.OutboxStatus;
import io.flowforge.domain.model.QueuePolicy;
import io.flowforge.domain.model.WorkerNode;
import io.flowforge.persistence.DeadLetterRepository;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.OutboxRepository;
import io.flowforge.persistence.QueuePolicyRepository;
import io.flowforge.persistence.WorkerNodeRepository;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Operational telemetry, queue policies, and real-time Server-Sent Events stream endpoints.
 */
@RestController
@RequestMapping("/api/v1")
public class ClusterTelemetryController {
    private final JobRepository jobRepository;
    private final WorkerNodeRepository workerRepository;
    private final OutboxRepository outboxRepository;
    private final DeadLetterRepository deadLetterRepository;
    private final QueuePolicyRepository queuePolicyRepository;
    private final EventStreamHub eventStreamHub;

    public ClusterTelemetryController(
            JobRepository jobRepository,
            WorkerNodeRepository workerRepository,
            OutboxRepository outboxRepository,
            DeadLetterRepository deadLetterRepository,
            QueuePolicyRepository queuePolicyRepository,
            EventStreamHub eventStreamHub
    ) {
        this.jobRepository = jobRepository;
        this.workerRepository = workerRepository;
        this.outboxRepository = outboxRepository;
        this.deadLetterRepository = deadLetterRepository;
        this.queuePolicyRepository = queuePolicyRepository;
        this.eventStreamHub = eventStreamHub;
    }

    @GetMapping("/cluster/overview")
    public ClusterOverviewResponse overview() {
        Map<JobStatus, Long> jobCounts = jobRepository.countByStatus();
        List<WorkerNode> workers = workerRepository.findAll();
        int healthy = 0;
        int suspect = 0;
        int draining = 0;
        int dead = 0;
        int totalCapacity = 0;
        int activeCapacity = 0;

        for (WorkerNode w : workers) {
            switch (w.status()) {
                case HEALTHY -> {
                    healthy++;
                    totalCapacity += w.maxConcurrency();
                    activeCapacity += w.activeConcurrency();
                }
                case SUSPECT -> suspect++;
                case DRAINING -> {
                    draining++;
                    activeCapacity += w.activeConcurrency();
                }
                case DEAD -> dead++;
                case REGISTERING -> {
                    // Pending activation; excluded from active capacity.
                }
            }
        }

        return new ClusterOverviewResponse(
                Instant.now(),
                jobCounts,
                outboxRepository.countByStatus(OutboxStatus.PENDING),
                deadLetterRepository.findRecent(200).size(),
                workers.size(),
                healthy,
                suspect,
                draining,
                dead,
                totalCapacity,
                activeCapacity,
                workers,
                queuePolicyRepository.findAll()
        );
    }

    @GetMapping("/queues")
    public List<QueuePolicy> queues() {
        return queuePolicyRepository.findAll();
    }

    @PutMapping("/queues")
    public QueuePolicy upsertQueue(@RequestBody QueuePolicy policy) {
        queuePolicyRepository.upsert(policy);
        return policy;
    }

    @GetMapping(value = "/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return eventStreamHub.subscribe();
    }

    @GetMapping("/events/recent")
    public List<DomainEventEnvelope> recentEvents() {
        return eventStreamHub.recentEvents();
    }
}
