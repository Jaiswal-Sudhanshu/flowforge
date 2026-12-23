# FlowForge Architecture

FlowForge is a distributed, fault-tolerant workflow and job execution platform engineered for predictable latency, strict state-machine correctness, and clear operational visibility.

```mermaid
flowchart LR
    Client["Client / Operator UI"] -->|REST + SSE| CP["flowforge-control-plane (:8080)"]
    CP -->|ACID Tx + Outbox| PG[("PostgreSQL 16")]
    CP -->|Lua Atomic Gates & Leases| Redis[("Redis 7")]
    CP -->|Outbox Relay| Kafka[("Apache Kafka (KRaft)")]
    Kafka -->|Priority Topics| W1["flowforge-worker #1 (:8081)"]
    Kafka -->|Priority Topics| W2["flowforge-worker #N (:808N)"]
    W1 -->|Register, Heartbeat, Ack/Nack| CP
    W2 -->|Register, Heartbeat, Ack/Nack| CP
    W1 -->|Lease Renew| Redis
    W2 -->|Lease Renew| Redis
    Prom["Prometheus"] -->|Scrape /actuator/prometheus| CP
    Prom -->|Scrape /actuator/prometheus| W1
    Prom -->|Scrape /actuator/prometheus| W2
    Graf["Grafana"] --> Prom
```

## Key Data Flows

### 1. Job & Workflow Submission
1. Client sends `POST /api/v1/workflows` (with optional `Idempotency-Key` header).
2. Control plane validates the DAG for acyclicity via Kahn's algorithm.
3. Single PostgreSQL transaction inserts `workflows`, `jobs` (`PENDING` if root, `BLOCKED` if dependent), `job_dependencies`, and `state_transitions`.
4. Outbox event `WorkflowSubmitted` is persisted for downstream audit/SSE broadcast.

### 2. Priority Scheduling & Dispatch
1. Scheduler polls `PENDING` jobs ordered by effective priority (`baseWeight + agingBonus`).
2. Redis Lua script atomically checks and increments both global queue concurrency and per-tenant concurrency limits.
3. Single PostgreSQL transaction advances job `PENDING -> DISPATCHED`, increments `fencing_token`, and inserts an `OutboxEvent` targeting the tier-specific Kafka topic (`flowforge.jobs.{tier}`).
4. Outbox Relay publishes pending rows to Kafka with idempotent producer settings (`acks=all`, `enable.idempotence=true`) and marks them `PUBLISHED`.

### 3. Execution, Heartbeats & Fencing
1. Worker consumes dispatch event from Kafka and verifies capability/capacity.
2. Worker calls `POST /api/v1/jobs/{jobId}/claim` (with `workerId` and `fencingToken`).
3. Control plane transitions `DISPATCHED -> RUNNING`, writes `ExecutionLease` + `JobAttempt`, and stores a Redis lease key with TTL.
4. Worker executes the registered `JobHandler` in a bounded virtual/platform thread pool with deadline enforcement and renews heartbeats on a fixed interval.
5. On completion/failure, worker submits `(fencingToken, outcome)`. Control plane rejects stale tokens with `409 Conflict`.

### 4. Failure Detection & Requeuing
1. Cluster Reaper scans `worker_nodes` for missed heartbeats:
   - `> suspectThreshold`: marks `SUSPECT`, excludes from new claims.
   - `> deadThreshold`: marks `DEAD`, expires held leases, increments `fencing_token`, transitions `RUNNING -> PENDING`, releases Redis concurrency slot, and emits `JobRequeued`.
2. Transient failures transition `RUNNING -> RETRY_SCHEDULED` with full-jitter exponential backoff. When `next_retry_at <= now()`, Retry Promoter moves them back to `PENDING`.
3. Terminal failures or exhausted retries transition `RUNNING -> DEAD_LETTERED`, insert `dead_letter_records`, and emit to `flowforge.dlq`.
4. Operators inspect and replay DLQ entries via `POST /api/v1/dlq/{id}/replay`.

## Failure Mode Matrix

| Failure Mode | Detection | Recovery |
|---|---|---|
| Worker hard crash (`SIGKILL`) | Missed heartbeats past `deadThreshold` | Reaper marks `DEAD`, requeues jobs with new `fencingToken` |
| Network partition / GC pause ("zombie worker") | Fencing token mismatch on completion | Stale write rejected (`409`); new lease holder wins safely |
| Downstream dependency outage | Repeated `TRANSIENT` handler exceptions | Exponential backoff with full jitter; DLQ after `maxAttempts` |
| Poison-pill payload | `TERMINAL` failure class | Immediate DLQ without wasting retry budget |
| Control plane crash mid-dispatch | Unprocessed `outbox_events` in PostgreSQL | Next leader/instance resumes outbox relay seamlessly |
| Kafka temporary unavailability | Outbox rows stay `PENDING` with retry count | Relay retries with backoff once broker recovers |
| Redis restart / flush | Concurrency counters miss or lease TTL absent | Control plane rebuilds active concurrency from PostgreSQL truth |
