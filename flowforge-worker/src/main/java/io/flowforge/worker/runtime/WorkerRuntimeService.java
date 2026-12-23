package io.flowforge.worker.runtime;

import io.flowforge.domain.model.FailureClass;
import io.flowforge.domain.model.Job;
import io.flowforge.worker.config.WorkerProperties;
import io.flowforge.worker.handler.JobExecutionResult;
import io.flowforge.worker.handler.JobHandler;
import io.flowforge.worker.handler.JobHandlerRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Autonomous worker runtime managing registration, heartbeat liveness, concurrency gating,
 * per-job lease renewal, handler timeouts, and graceful shutdown draining.
 */
@Service
public class WorkerRuntimeService {
    private static final Logger log = LoggerFactory.getLogger(WorkerRuntimeService.class);

    private final WorkerProperties properties;
    private final ControlPlaneClient controlPlaneClient;
    private final JobHandlerRegistry handlerRegistry;
    private final Semaphore capacitySemaphore;
    private final ExecutorService executionPool;
    private final ScheduledExecutorService leaseRenewer;
    private final AtomicInteger activeJobs = new AtomicInteger(0);
    private final AtomicBoolean draining = new AtomicBoolean(false);
    private final AtomicBoolean registered = new AtomicBoolean(false);

    public WorkerRuntimeService(
            WorkerProperties properties,
            ControlPlaneClient controlPlaneClient,
            JobHandlerRegistry handlerRegistry
    ) {
        this.properties = properties;
        this.controlPlaneClient = controlPlaneClient;
        this.handlerRegistry = handlerRegistry;
        this.capacitySemaphore = new Semaphore(properties.maxConcurrency());
        this.executionPool = Executors.newVirtualThreadPerTaskExecutor();
        this.leaseRenewer = Executors.newSingleThreadScheduledExecutor();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        registered.set(controlPlaneClient.register());
    }

    @Scheduled(fixedDelayString = "${flowforge.worker.heartbeat-interval-ms:5000}")
    public void sendHeartbeat() {
        if (!registered.get()) {
            registered.set(controlPlaneClient.register());
            return;
        }
        controlPlaneClient.heartbeat(activeJobs.get(), draining.get());
    }

    public boolean canAccept(String jobType, String queueName) {
        if (draining.get()) {
            return false;
        }
        boolean typeOk = properties.supportedJobTypes().contains("*") || properties.supportedJobTypes().contains(jobType);
        boolean queueOk = properties.queueAffinities().contains("*") || properties.queueAffinities().contains(queueName);
        return typeOk && queueOk && capacitySemaphore.availablePermits() > 0;
    }

    public void processDispatch(UUID jobId, long fencingToken, long timeoutMs) {
        if (draining.get() || !capacitySemaphore.tryAcquire()) {
            return;
        }
        activeJobs.incrementAndGet();
        executionPool.submit(() -> executeSafely(jobId, fencingToken, timeoutMs));
    }

    private void executeSafely(UUID jobId, long fencingToken, long timeoutMs) {
        long startNanos = System.nanoTime();
        ScheduledFuture<?> renewTask = null;
        try {
            Optional<Job> claimedOpt = controlPlaneClient.claim(jobId, fencingToken);
            if (claimedOpt.isEmpty()) {
                return;
            }
            Job job = claimedOpt.get();
            JobHandler handler = handlerRegistry.resolve(job.jobType());
            if (handler == null) {
                controlPlaneClient.fail(
                        jobId, fencingToken, FailureClass.TERMINAL,
                        "UNKNOWN_JOB_TYPE", "No handler registered for " + job.jobType(), 0L
                );
                return;
            }

            AtomicBoolean leaseLost = new AtomicBoolean(false);
            long renewMs = Math.max(2_000L, properties.leaseRenewIntervalMs());
            renewTask = leaseRenewer.scheduleAtFixedRate(() -> {
                if (!controlPlaneClient.renewLease(jobId, fencingToken)) {
                    leaseLost.set(true);
                }
            }, renewMs, renewMs, TimeUnit.MILLISECONDS);

            CompletableFuture<JobExecutionResult> future = CompletableFuture.supplyAsync(
                    () -> handler.execute(jobId.toString(), job.payloadJson()),
                    executionPool
            );
            JobExecutionResult result = future.get(Math.max(1_000L, timeoutMs), TimeUnit.MILLISECONDS);
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            if (leaseLost.get()) {
                log.warn("Suppressing commit for job={} token={} because lease was lost", jobId, fencingToken);
                return;
            }

            switch (result) {
                case JobExecutionResult.Success ok ->
                        controlPlaneClient.complete(jobId, fencingToken, ok.resultJson(), durationMs);
                case JobExecutionResult.Failure fail ->
                        controlPlaneClient.fail(jobId, fencingToken, fail.failureClass(),
                                fail.errorCode(), fail.errorMessage(), durationMs);
            }
        } catch (TimeoutException ex) {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            controlPlaneClient.fail(jobId, fencingToken, FailureClass.TRANSIENT, "HANDLER_TIMEOUT", ex.getMessage(), durationMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            controlPlaneClient.fail(jobId, fencingToken, FailureClass.TRANSIENT, "WORKER_INTERRUPTED", ex.getMessage(), durationMs);
        } catch (ExecutionException ex) {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            controlPlaneClient.fail(jobId, fencingToken, FailureClass.TRANSIENT, "UNHANDLED_EXCEPTION", cause.getMessage(), durationMs);
        } finally {
            if (renewTask != null) {
                renewTask.cancel(false);
            }
            activeJobs.decrementAndGet();
            capacitySemaphore.release();
        }
    }

    @PreDestroy
    public void drainAndShutdown() {
        draining.set(true);
        log.info("Worker {} entering graceful drain with {} active jobs", properties.workerId(), activeJobs.get());
        controlPlaneClient.heartbeat(activeJobs.get(), true);

        long deadline = System.currentTimeMillis() + properties.drainTimeoutMs();
        while (activeJobs.get() > 0 && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(200L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        executionPool.shutdown();
        leaseRenewer.shutdownNow();
    }
}
