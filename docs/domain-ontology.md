# FlowForge Domain Ontology

This document defines the canonical **ubiquitous language**, **bounded contexts**, **semantic relationships**, **state-machine laws**, and **invariants** for FlowForge. All database tables, Kafka events, REST DTOs, metrics, and UI labels MUST adhere to these exact terms.

---

## 1. Bounded Contexts

| Context | Responsibility | Owns |
|---|---|---|
| **Workflow Definition & Submission** | Accepts idempotent workflow/job DAG submissions, validates acyclicity and policies | `Workflow`, `WorkflowDefinition`, `JobDependency`, `IdempotencyKey` |
| **Scheduling & Dispatch** | Resolves ready jobs, prevents priority starvation via aging, enforces concurrency quotas, publishes dispatch events via outbox | `PriorityTier`, `QueuePolicy`, `ConcurrencyGate`, `OutboxEvent` |
| **Execution & Lease Management** | Assigns jobs to capable workers, guards exclusivity with monotonic fencing tokens, records attempts | `Job`, `JobAttempt`, `ExecutionLease`, `FencingToken` |
| **Cluster Membership & Liveness** | Tracks worker registration, capabilities, capacity, and heartbeat TTLs; reaps dead workers and requeues stranded jobs | `WorkerNode`, `WorkerCapability`, `Heartbeat`, `RequeueDecision` |
| **Fault Tolerance & Recovery** | Classifies failures (transient vs terminal), computes exponential backoff + full jitter, routes poison pills to DLQ | `RetryPolicy`, `BackoffSchedule`, `FailureClass`, `DeadLetterRecord` |
| **Observability & Audit** | Append-only state transitions, correlation IDs, Prometheus metrics, real-time SSE projections | `StateTransition`, `DomainEventEnvelope` |

---

## 2. Core Entities & Value Objects

```mermaid
erDiagram
    WORKFLOW ||--|{ JOB : contains
    JOB ||--o{ JOB_DEPENDENCY : "depends on"
    JOB ||--o{ JOB_ATTEMPT : "executed via"
    JOB ||--o{ STATE_TRANSITION : "audited by"
    JOB ||--o| DEAD_LETTER_RECORD : "parked in"
    WORKER_NODE ||--o{ JOB_ATTEMPT : executes
    WORKER_NODE ||--o{ EXECUTION_LEASE : holds
    JOB ||--o| EXECUTION_LEASE : "guarded by"
    OUTBOX_EVENT }o--|| JOB : "publishes for"
```

### Aggregates & Entities
- **`Workflow`**: A named, versioned Directed Acyclic Graph (DAG) of jobs submitted as a single logical unit of work. Has a lifecycle derived from its member jobs (`PENDING`, `RUNNING`, `COMPLETED`, `FAILED`, `PARTIALLY_FAILED`, `CANCELLED`).
- **`Job`**: The atomic schedulable unit of work. Belongs to a `Workflow`, carries a `queueName`, `jobType`, `PriorityTier`, `payload` (JSON), `RetryPolicy`, `timeoutMs`, `maxAttempts`, `concurrencyKey`, `idempotencyKey`, and monotonic `fencingToken`.
- **`JobAttempt`**: Immutable record of one concrete execution attempt (`attemptNumber`, `workerId`, `fencingToken`, `startedAt`, `finishedAt`, `outcome`, `errorCode`, `errorMessage`, `durationMs`).
- **`WorkerNode`**: An autonomous execution process registered with the control plane. Advertises `workerId`, `hostname`, `supportedJobTypes`, `queueAffinities`, `maxConcurrency`, `activeConcurrency`, `status` (`HEALTHY`, `DEGRADED`, `DRAINING`, `DEAD`), and `lastHeartbeatAt`.
- **`ExecutionLease`**: Time-bounded exclusive right granted to a single `WorkerNode` to execute a `Job` under a specific monotonic `FencingToken`. Renewed via heartbeats; invalidated upon expiry or release.
- **`DeadLetterRecord`**: Durable quarantine entry for jobs that exhausted `maxAttempts` or suffered a `TERMINAL` / poison-pill failure. Captures root cause, payload snapshot, total attempts, and replay metadata (`replayedAt`, `replayedBy`, `replayCount`).
- **`OutboxEvent`**: Transactional outbox row persisted atomically in PostgreSQL alongside domain state mutations and relayed asynchronously to Kafka (`PENDING`, `PUBLISHED`, `FAILED`).
- **`StateTransition`**: Append-only immutable audit log recording every legal transition `(entityType, entityId, fromState, toState, reason, actor, correlationId, occurredAt)`.

### Value Objects (Immutable)
- **`WorkflowId`**, **`JobId`**, **`WorkerId`**, **`AttemptId`**, **`CorrelationId`**: Strongly typed UUID-backed identifiers.
- **`FencingToken`**: Strictly monotonically increasing `long` (`>= 1`) issued on every new dispatch/lease acquisition. Any worker mutation presenting a token `< currentToken` MUST be rejected (`409 Conflict` / fenced out).
- **`PriorityTier`**: Ordered enum: `CRITICAL (100)`, `HIGH (75)`, `NORMAL (50)`, `LOW (25)`.
- **`EffectivePriorityScore`**: Computed score combining `baseWeight + agingBonus` so starved `LOW` jobs eventually overtake fresh `NORMAL`/`HIGH` bursts without violating `CRITICAL` SLA guarantees.
- **`RetryPolicy`**: `(maxAttempts, initialDelayMs, maxDelayMs, multiplier, jitterStrategy)`.
- **`QueuePolicy`**: `(queueName, maxGlobalConcurrency, maxPerTenantConcurrency, defaultPriority)`.
- **`FailureClass`**: `TRANSIENT` (retryable: timeout, network blip, worker crash, 5xx) vs `TERMINAL` (non-retryable: schema invalid, poisoned payload, unauthorized).
- **`WorkerStatus`**: `REGISTERING`, `HEALTHY`, `SUSPECT`, `DRAINING`, `DEAD`.

---

## 3. Formal Job State Machine

```mermaid
stateDiagram-v2
    [*] --> BLOCKED : "has unmet dependencies"
    [*] --> PENDING : "no dependencies"
    BLOCKED --> PENDING : "all upstream jobs SUCCEEDED"
    BLOCKED --> CANCELLED : "upstream FAILED/CANCELLED"
    PENDING --> DISPATCHED : "scheduler publishes via outbox"
    DISPATCHED --> RUNNING : "worker acquires fenced lease"
    DISPATCHED --> PENDING : "dispatch ack timeout / requeue"
    RUNNING --> SUCCEEDED : "handler ok (valid fencing token)"
    RUNNING --> RETRY_SCHEDULED : "transient failure & attempts < max"
    RUNNING --> PENDING : "worker crash / lease expired (requeue)"
    RUNNING --> DEAD_LETTERED : "terminal failure or attempts >= max"
    RUNNING --> CANCELLED : "operator cancellation"
    RETRY_SCHEDULED --> PENDING : "nextRetryAt reached"
    DEAD_LETTERED --> PENDING : "manual DLQ replay"
    PENDING --> CANCELLED : "operator cancellation"
    DISPATCHED --> CANCELLED : "operator cancellation"
    RETRY_SCHEDULED --> CANCELLED : "operator cancellation"
    SUCCEEDED --> [*]
    CANCELLED --> [*]
```

### Legal Transition Matrix (Enforced in `JobStateMachine`)
No layer may mutate `Job.status` directly. Every state change MUST pass through `JobStateMachine.assertLegalTransition(from, to)`.

| From State | Allowed Next States |
|---|---|
| `BLOCKED` | `PENDING`, `CANCELLED` |
| `PENDING` | `DISPATCHED`, `CANCELLED` |
| `DISPATCHED` | `RUNNING`, `PENDING`, `CANCELLED` |
| `RUNNING` | `SUCCEEDED`, `RETRY_SCHEDULED`, `PENDING`, `DEAD_LETTERED`, `CANCELLED` |
| `RETRY_SCHEDULED` | `PENDING`, `CANCELLED` |
| `DEAD_LETTERED` | `PENDING` (manual replay only) |
| `SUCCEEDED` | *(terminal)* |
| `CANCELLED` | *(terminal)* |

---

## 4. Non-Negotiable System Invariants

1. **Idempotent Submission**: Re-submitting `(tenantId, idempotencyKey)` MUST return the existing `Workflow`/`Job` without duplicating execution or side effects.
2. **Acyclic Workflows**: Every `Workflow` DAG MUST pass topological cycle detection (Kahn's algorithm) before persistence.
3. **Dual-Write Elimination**: State mutation + `OutboxEvent` insert MUST occur inside a single PostgreSQL ACID transaction. Kafka is NEVER called inside a DB transaction.
4. **Fenced Exclusivity**: At most one active `ExecutionLease` exists per `Job`. A delayed/partitioned zombie worker holding an older `FencingToken` CANNOT commit `SUCCEEDED`, `FAILED`, or renew the lease.
5. **At-Least-Once Execution, Idempotent Effects**: Because networks partition, workers are designed assuming redelivery can occur; every worker callback carries `(jobId, attemptNumber, fencingToken)`.
6. **Bounded Starvation**: Aging bonus accrues linearly with wait time (capped) so `LOW` priority jobs cannot starve indefinitely under sustained `HIGH`/`NORMAL` load.
7. **Full-Jitter Exponential Backoff**:
   `delay = random(0, min(maxDelayMs, initialDelayMs * multiplier^(attempt - 1)))`
   eliminates thundering-herd retry storms during downstream outages.
8. **Lease-Backed Failure Detection**: A worker missing heartbeats beyond `suspectThreshold` enters `SUSPECT` (stops receiving new work); beyond `deadThreshold` enters `DEAD` and all its `RUNNING` jobs are automatically requeued with incremented fencing tokens.
9. **Zero Silent Drops**: Every failure either schedules a retry or produces a durable `DeadLetterRecord` with full diagnostic context and an explicit `StateTransition`.
10. **Graceful Drain**: On `SIGTERM`, workers flip to `DRAINING`, stop polling Kafka partitions, wait up to `drainTimeout` for in-flight jobs, and release/requeue unfinished leases cleanly.

---

## 5. Canonical Kafka Topic & Event Ontology

| Topic | Partition Key | Purpose |
|---|---|---|
| `flowforge.jobs.critical` | `concurrencyKey` or `jobId` | Dispatch events for `CRITICAL` tier |
| `flowforge.jobs.high` | `concurrencyKey` or `jobId` | Dispatch events for `HIGH` tier |
| `flowforge.jobs.normal` | `concurrencyKey` or `jobId` | Dispatch events for `NORMAL` tier |
| `flowforge.jobs.low` | `concurrencyKey` or `jobId` | Dispatch events for `LOW` tier |
| `flowforge.jobs.lifecycle` | `jobId` | `JobSucceeded`, `JobRetryScheduled`, `JobRequeued`, `JobDeadLettered`, `JobCancelled` |
| `flowforge.workers.events` | `workerId` | `WorkerRegistered`, `WorkerHeartbeat`, `WorkerDraining`, `WorkerDead` |
| `flowforge.dlq` | `jobId` | Immutable quarantine stream mirroring `DeadLetterRecord` |

Every message uses `DomainEventEnvelope`:
- `eventId` (UUID, consumer dedup key)
- `eventType` (semantic past-tense name, e.g., `JobDispatched`)
- `schemaVersion` (integer, starting at `1`)
- `aggregateType` (`WORKFLOW` | `JOB` | `WORKER`)
- `aggregateId`
- `correlationId`
- `fencingToken` (nullable for non-job events)
- `occurredAt` (ISO-8601 UTC instant)
- `payload` (structured JSON)
