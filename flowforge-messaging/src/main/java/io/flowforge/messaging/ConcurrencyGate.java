package io.flowforge.messaging;

import java.util.UUID;

/**
 * Abstraction for distributed global and per-tenant concurrency limits.
 */
public interface ConcurrencyGate {
    boolean tryAcquire(UUID jobId, String queueName, String tenantId, int maxGlobal, int maxPerTenant);

    void release(UUID jobId, String queueName, String tenantId);

    void reconcile(String queueName, String tenantId, long activeGlobal, long activeTenant);
}
