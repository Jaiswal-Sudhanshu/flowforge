package io.flowforge.controlplane.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.controlplane.config.FlowForgeMetrics;
import io.flowforge.controlplane.config.FlowForgeProperties;
import io.flowforge.controlplane.event.EventStreamHub;
import io.flowforge.domain.event.DomainEventEnvelope;
import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.OutboxStatus;
import io.flowforge.domain.model.PriorityTier;
import io.flowforge.domain.model.QueuePolicy;
import io.flowforge.domain.model.StateTransition;
import io.flowforge.messaging.ConcurrencyGate;
import io.flowforge.messaging.JobDispatchMessage;
import io.flowforge.messaging.OutboxRelay;
import io.flowforge.persistence.JobRepository;
import io.flowforge.persistence.OutboxRecord;
import io.flowforge.persistence.OutboxRepository;
import io.flowforge.persistence.QueuePolicyRepository;
import io.flowforge.persistence.StateTransitionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Background control-plane loops: priority scheduling with Redis Lua concurrency gates,
 * exponential-backoff retry promotion, transactional outbox relay, and cluster reaping.
 */
@Service
@ConditionalOnProperty(name = "flowforge.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerService {
    private static final Logger log = LoggerFactory.getLogger(SchedulerService.class);
    private static final QueuePolicy DEFAULT_POLICY = new QueuePolicy("default", 64, 16, PriorityTier.NORMAL);

    private final JobRepository jobRepository;
    private final QueuePolicyRepository queuePolicyRepository;
    private final OutboxRepository outboxRepository;
    private final StateTransitionRepository transitionRepository;
    private final ConcurrencyGate concurrencyGate;
    private final OutboxRelay outboxRelay;
    private final ClusterService clusterService;
    private final EventStreamHub eventStreamHub;
    private final FlowForgeMetrics metrics;
    private final FlowForgeProperties properties;
    private final ObjectMapper objectMapper;

    public SchedulerService(
            JobRepository jobRepository,
            QueuePolicyRepository queuePolicyRepository,
            OutboxRepository outboxRepository,
            StateTransitionRepository transitionRepository,
            ConcurrencyGate concurrencyGate,
            OutboxRelay outboxRelay,
            ClusterService clusterService,
            EventStreamHub eventStreamHub,
            FlowForgeMetrics metrics,
            FlowForgeProperties properties,
            ObjectMapper objectMapper
    ) {
        this.jobRepository = jobRepository;
        this.queuePolicyRepository = queuePolicyRepository;
        this.outboxRepository = outboxRepository;
        this.transitionRepository = transitionRepository;
        this.concurrencyGate = concurrencyGate;
        this.outboxRelay = outboxRelay;
        this.clusterService = clusterService;
        this.eventStreamHub = eventStreamHub;
        this.metrics = metrics;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${flowforge.scheduler-interval-ms:500}")
    @Transactional
    public void dispatchReadyJobs() {
        List<Job> candidates = jobRepository.lockPendingCandidates(properties.schedulerBatchSize());
        Instant now = Instant.now();

        for (Job job : candidates) {
            QueuePolicy policy = queuePolicyRepository.findByName(job.queueName()).orElse(DEFAULT_POLICY);
            boolean acquired = concurrencyGate.tryAcquire(
                    job.id(),
                    job.queueName(),
                    job.tenantId(),
                    policy.maxGlobalConcurrency(),
                    policy.maxPerTenantConcurrency()
            );
            if (!acquired) {
                continue;
            }

            long fencingToken = jobRepository.markDispatchedIncrementingToken(job.id(), now);
            JobDispatchMessage message = new JobDispatchMessage(
                    job.id(),
                    job.workflowId(),
                    job.tenantId(),
                    job.jobType(),
                    job.queueName(),
                    job.priority(),
                    fencingToken,
                    job.timeoutMs(),
                    job.concurrencyKey(),
                    job.workflowId().toString(),
                    now
            );
            String payloadJson = toJson(message);
            String partitionKey = (job.concurrencyKey() == null || job.concurrencyKey().isBlank())
                    ? job.id().toString()
                    : job.concurrencyKey();

            outboxRepository.insert(new OutboxRecord(
                    UUID.randomUUID(),
                    job.priority().kafkaTopic(),
                    partitionKey,
                    "JobDispatched",
                    DomainEventEnvelope.CURRENT_SCHEMA_VERSION,
                    "JOB",
                    job.id().toString(),
                    job.workflowId().toString(),
                    fencingToken,
                    payloadJson,
                    OutboxStatus.PENDING,
                    0,
                    null,
                    now,
                    null
            ));

            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(),
                    "JOB",
                    job.id().toString(),
                    JobStatus.PENDING.name(),
                    JobStatus.DISPATCHED.name(),
                    "Dispatched to " + job.priority().kafkaTopic() + " (token=" + fencingToken + ")",
                    "scheduler",
                    job.workflowId().toString(),
                    now
            ));

            eventStreamHub.publish("JobDispatched", "JOB", job.id().toString(), job.workflowId().toString(),
                    fencingToken, payloadJson);
            metrics.jobDispatched();
        }
    }

    @Scheduled(fixedDelayString = "${flowforge.retry-promoter-interval-ms:1000}")
    @Transactional
    public void promoteDueRetries() {
        Instant now = Instant.now();
        List<Job> due = jobRepository.lockDueRetries(now, properties.schedulerBatchSize());
        for (Job job : due) {
            jobRepository.promoteRetryToPending(job.id(), now);
            transitionRepository.append(new StateTransition(
                    UUID.randomUUID(),
                    "JOB",
                    job.id().toString(),
                    JobStatus.RETRY_SCHEDULED.name(),
                    JobStatus.PENDING.name(),
                    "Backoff window elapsed; ready for retry",
                    "retry-promoter",
                    job.workflowId().toString(),
                    now
            ));
        }
    }

    @Scheduled(fixedDelayString = "${flowforge.outbox-relay-interval-ms:250}")
    public void relayOutbox() {
        try {
            outboxRelay.relayBatch();
        } catch (RuntimeException ex) {
            log.debug("Outbox relay cycle deferred: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${flowforge.reaper-interval-ms:5000}")
    public void reapStaleWorkers() {
        try {
            clusterService.reapStaleWorkersAndExpiredLeases();
        } catch (RuntimeException ex) {
            log.debug("Reaper cycle deferred: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${flowforge.reconcile-interval-ms:30000}")
    public void reconcileConcurrencyCounters() {
        try {
            for (QueuePolicy policy : queuePolicyRepository.findAll()) {
                long activeGlobal = jobRepository.countActiveByQueue(policy.queueName());
                concurrencyGate.reconcile(policy.queueName(), null, activeGlobal, 0L);
            }
        } catch (RuntimeException ex) {
            log.debug("Concurrency reconcile deferred: {}", ex.getMessage());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize JobDispatchMessage", e);
        }
    }
}
