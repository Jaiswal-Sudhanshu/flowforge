package io.flowforge.controlplane.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.controlplane.api.dto.ProtocolRequests;
import io.flowforge.controlplane.config.FlowForgeMetrics;
import io.flowforge.controlplane.config.FlowForgeProperties;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.model.AttemptOutcome;
import io.flowforge.domain.model.ExecutionLease;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.StateTransition;
import io.flowforge.domain.model.WorkerNode;
import io.flowforge.domain.model.WorkerStatus;
import io.flowforge.messaging.ConcurrencyGate;
import io.flowforge.persistence.ExecutionLeaseRepository;
import io.flowforge.persistence.JobAttemptRepository;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.StateTransitionRepository;
import io.flowforge.persistence.WorkerNodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Manages worker registration, heartbeat processing, graceful draining,
 * stale-worker failure detection, expired lease reaping, and automatic job requeuing.
 */
@Service
public class ClusterService {
    private static final Logger log = LoggerFactory.getLogger(ClusterService.class);

    private final WorkerNodeRepository workerRepository;
    private final ExecutionLeaseRepository leaseRepository;
    private final JobRepository jobRepository;
    private final JobAttemptRepository attemptRepository;
    private final StateTransitionRepository transitionRepository;
    private final ConcurrencyGate concurrencyGate;
    private final EventStreamHub eventStreamHub;
    private final FlowForgeMetrics metrics;
    private final FlowForgeProperties properties;
    private final ObjectMapper objectMapper;

    public ClusterService(
            WorkerNodeRepository workerRepository,
            ExecutionLeaseRepository leaseRepository,
            JobRepository jobRepository,
            JobAttemptRepository attemptRepository,
            StateTransitionRepository transitionRepository,
            ConcurrencyGate concurrencyGate,
            EventStreamHub eventStreamHub,
            FlowForgeMetrics metrics,
            FlowForgeProperties properties,
            ObjectMapper objectMapper
    ) {
        this.workerRepository = workerRepository;
        this.leaseRepository = leaseRepository;
        this.jobRepository = jobRepository;
        this.attemptRepository = attemptRepository;
        this.transitionRepository = transitionRepository;
        this.concurrencyGate = concurrencyGate;
        this.eventStreamHub = eventStreamHub;
        this.metrics = metrics;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WorkerNode register(ProtocolRequests.WorkerRegisterRequest request) {
        Instant now = Instant.now();
        WorkerNode node = new WorkerNode(
                request.workerId(),
                request.hostname(),
                request.port(),
                request.supportedJobTypes() == null ? List.of("*") : List.copyOf(request.supportedJobTypes()),
                request.queueAffinities() == null ? List.of("default") : List.copyOf(request.queueAffinities()),
                request.maxConcurrency(),
                0,
                WorkerStatus.HEALTHY,
                now,
                now,
                now
        );
        workerRepository.upsert(node);
        transitionRepository.append(new StateTransition(
                UUID.randomUUID(),
                "WORKER",
                node.workerId(),
                null,
                WorkerStatus.HEALTHY.name(),
                "Worker registered with maxConcurrency=" + node.maxConcurrency(),
                node.workerId(),
                node.workerId(),
                now
        ));
        eventStreamHub.publish("WorkerRegistered", "WORKER", node.workerId(), node.workerId(), null,
                toJson(Map.of("workerId", node.workerId(), "maxConcurrency", node.maxConcurrency())));
        return node;
    }

    @Transactional
    public WorkerNode heartbeat(String workerId, ProtocolRequests.WorkerHeartbeatRequest request) {
        WorkerNode existing = workerRepository.findById(workerId)
                .orElseThrow(() -> new NoSuchElementException("Worker not registered: " + workerId));
        Instant now = Instant.now();
        WorkerStatus nextStatus = request.draining() || existing.status() == WorkerStatus.DRAINING
                ? WorkerStatus.DRAINING
                : WorkerStatus.HEALTHY;
        workerRepository.recordHeartbeat(workerId, request.activeConcurrency(), nextStatus, now);

        if (existing.status() != nextStatus) {
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(),
                    "WORKER",
                    workerId,
                    existing.status().name(),
                    nextStatus.name(),
                    nextStatus == WorkerStatus.HEALTHY ? "Heartbeat recovered" : "Worker entered draining state",
                    workerId,
                    workerId,
                    now
            ));
        }
        return workerRepository.findById(workerId).orElseThrow();
    }

    @Transactional
    public WorkerNode markDraining(String workerId) {
        WorkerNode existing = workerRepository.findById(workerId)
                .orElseThrow(() -> new NoSuchElementException("Worker not registered: " + workerId));
        Instant now = Instant.now();
        workerRepository.updateStatus(workerId, WorkerStatus.DRAINING, now);
        transitionRepository.append(new StateTransition(
                UUID.randomUUID(),
                "WORKER",
                workerId,
                existing.status().name(),
                WorkerStatus.DRAINING.name(),
                "Operator initiated graceful drain",
                "operator",
                workerId,
                now
        ));
        eventStreamHub.publish("WorkerDraining", "WORKER", workerId, workerId, null,
                toJson(Map.of("workerId", workerId)));
        return workerRepository.findById(workerId).orElseThrow();
    }

    public List<WorkerNode> listWorkers() {
        return workerRepository.findAll();
    }

    @Transactional
    public int reapStaleWorkersAndExpiredLeases() {
        Instant now = Instant.now();
        int requeued = 0;

        Instant suspectBefore = now.minus(properties.workerSuspectAfter());
        for (WorkerNode stale : workerRepository.findStaleHealthy(suspectBefore)) {
            workerRepository.updateStatus(stale.workerId(), WorkerStatus.SUSPECT, now);
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(), "WORKER", stale.workerId(),
                    WorkerStatus.HEALTHY.name(), WorkerStatus.SUSPECT.name(),
                    "Missed heartbeat beyond suspect threshold", "reaper", stale.workerId(), now
            ));
            eventStreamHub.publish("WorkerSuspect", "WORKER", stale.workerId(), stale.workerId(), null,
                    toJson(Map.of("workerId", stale.workerId())));
        }

        Instant deadBefore = now.minus(properties.workerDeadAfter());
        for (WorkerNode dead : workerRepository.findDeadCandidates(deadBefore)) {
            log.warn("Marking worker DEAD due to expired heartbeat: {}", dead.workerId());
            workerRepository.updateStatus(dead.workerId(), WorkerStatus.DEAD, now);
            metrics.workerMarkedDead();
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(), "WORKER", dead.workerId(),
                    dead.status().name(), WorkerStatus.DEAD.name(),
                    "Missed heartbeat beyond dead threshold", "reaper", dead.workerId(), now
            ));
            eventStreamHub.publish("WorkerDead", "WORKER", dead.workerId(), dead.workerId(), null,
                    toJson(Map.of("workerId", dead.workerId())));

            for (Job stranded : jobRepository.findActiveByWorker(dead.workerId())) {
                requeueStrandedJob(stranded, "Worker heartbeat expired: " + dead.workerId(), now);
                requeued++;
            }
        }

        for (ExecutionLease expired : leaseRepository.findExpiredActive(now)) {
            leaseRepository.release(expired.jobId(), expired.fencingToken(), now);
            attemptRepository.completeLatestByFencingToken(
                    expired.jobId(), expired.fencingToken(), AttemptOutcome.LEASE_EXPIRED,
                    "LEASE_EXPIRED", "Execution lease expired before completion", null, now
            );
            jobRepository.findById(expired.jobId()).ifPresent(job -> {
                if (job.status() == JobStatus.RUNNING && job.fencingToken() == expired.fencingToken()) {
                    requeueStrandedJob(job, "Execution lease expired", now);
                }
            });
            requeued++;
        }

        return requeued;
    }

    private void requeueStrandedJob(Job job, String reason, Instant now) {
        int updated = jobRepository.requeueFromWorker(job.id(), reason, now);
        if (updated > 0) {
            if (job.fencingToken() > 0) {
                leaseRepository.release(job.id(), job.fencingToken(), now);
            }
            concurrencyGate.release(job.id(), job.queueName(), job.tenantId());
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(), "JOB", job.id().toString(),
                    job.status().name(), JobStatus.PENDING.name(),
                    reason, "reaper", job.workflowId().toString(), now
            ));
            eventStreamHub.publish("JobRequeued", "JOB", job.id().toString(), job.workflowId().toString(),
                    job.fencingToken() + 1, toJson(Map.of("jobId", job.id().toString(), "reason", reason)));
            metrics.jobRequeued();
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
