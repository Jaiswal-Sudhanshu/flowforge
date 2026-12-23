package io.flowforge.controlplane.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Central Prometheus/Micrometer telemetry counters for FlowForge control-plane invariants.
 */
@Component
public class FlowForgeMetrics {
    private final Counter workflowsSubmitted;
    private final Counter jobsDispatched;
    private final Counter jobsSucceeded;
    private final Counter jobsRetryScheduled;
    private final Counter jobsRequeued;
    private final Counter jobsDeadLettered;
    private final Counter jobsFencedOut;
    private final Counter workersMarkedDead;
    private final Counter dlqReplayed;

    public FlowForgeMetrics(MeterRegistry registry) {
        this.workflowsSubmitted = registry.counter("flowforge.workflows.submitted");
        this.jobsDispatched = registry.counter("flowforge.jobs.dispatched");
        this.jobsSucceeded = registry.counter("flowforge.jobs.succeeded");
        this.jobsRetryScheduled = registry.counter("flowforge.jobs.retry_scheduled");
        this.jobsRequeued = registry.counter("flowforge.jobs.requeued");
        this.jobsDeadLettered = registry.counter("flowforge.jobs.dead_lettered");
        this.jobsFencedOut = registry.counter("flowforge.jobs.fenced_out");
        this.workersMarkedDead = registry.counter("flowforge.workers.marked_dead");
        this.dlqReplayed = registry.counter("flowforge.dlq.replayed");
    }

    public void workflowSubmitted() {
        workflowsSubmitted.increment();
    }

    public void jobDispatched() {
        jobsDispatched.increment();
    }

    public void jobSucceeded() {
        jobsSucceeded.increment();
    }

    public void jobRetryScheduled() {
        jobsRetryScheduled.increment();
    }

    public void jobRequeued() {
        jobsRequeued.increment();
    }

    public void jobDeadLettered() {
        jobsDeadLettered.increment();
    }

    public void jobFencedOut() {
        jobsFencedOut.increment();
    }

    public void workerMarkedDead() {
        workersMarkedDead.increment();
    }

    public void dlqReplayed() {
        dlqReplayed.increment();
    }
}
