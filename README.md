# FlowForge

**Live Operational Console (Simulation Sandbox):** https://jaiswal-sudhanshu.github.io/flowforge/

**Distributed Workflow Execution Platform** engineered with **Java 21**, **Spring Boot 3.4**, **Apache Kafka (KRaft)**, **PostgreSQL 16**, **Redis 7**, **Prometheus/Grafana**, and a **React + Vanilla CSS** operational console.

## Architecture Highlights
- **Formal Domain Ontology & State Machine** ([docs/domain-ontology.md](docs/domain-ontology.md)) — pure Java 21 domain kernel enforcing every legal job and worker transition, Kahn's DAG cycle check, and bounded priority aging.
- **Transactional Outbox + Kafka** ([ADR-0001](docs/adr/0001-transactional-outbox-and-kafka.md)) — PostgreSQL `FOR UPDATE SKIP LOCKED` outbox relay with idempotent Kafka producer (`acks=all`, `enable.idempotence=true`).
- **Monotonic Fencing Tokens & Heartbeat Leases** ([ADR-0002](docs/adr/0002-fencing-tokens-and-heartbeat-leases.md)) — prevents split-brain completions from partitioned or GC-paused zombie workers (`409 Conflict` on stale token).
- **Priority Scheduling with Aging** ([ADR-0003](docs/adr/0003-priority-scheduling-and-aging.md)) — `CRITICAL`, `HIGH`, `NORMAL`, and `LOW` Kafka tiers paired with starvation-preventing wait-time aging in SQL.
- **Atomic Redis Lua Concurrency Gates** ([ADR-0004](docs/adr/0004-redis-concurrency-gates-and-lua.md)) — race-free global queue and per-tenant concurrency limits with automatic reconciliation.
- **Exponential Backoff + Full Jitter & DLQ** — transient retries without thundering herds; immediate poison-pill quarantine and one-click operator replay.
- **Real-Time Operational Console (`flowforge-ui`)** — DAG topology viewer, job attempt/transition audit drawer, worker fleet & heartbeat monitor, queue saturation meters, live SSE feed, and transparent Simulation Sandbox when `:8080` is offline.

## Modules
| Module | Responsibility |
|---|---|
| `flowforge-domain` | Pure Java 21 domain model, sealed events, state machines, DAG validator, backoff calculator, priority scoring |
| `flowforge-persistence` | PostgreSQL Flyway schema (`V1__initial_schema.sql`), `JdbcClient` repositories, transactional outbox store |
| `flowforge-messaging` | Kafka topic contracts, `JobDispatchMessage`, `OutboxRelay`, atomic Redis Lua scripts (`acquire_slot.lua`, `release_slot.lua`) |
| `flowforge-control-plane` | REST API + OpenAPI, priority scheduler, retry promoter, stale-worker/lease reaper, DLQ replay, Prometheus metrics, SSE hub |
| `flowforge-worker` | Dynamic worker registration, heartbeats, virtual-thread executor, lease renewal, deadline timeout, pluggable handlers, graceful drain |
| `flowforge-ui` | Vite + React 19 + custom Vanilla CSS precision operational console |

## REST API Surface
| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/v1/workflows` | Submit workflow DAG (supports `Idempotency-Key` & `X-Correlation-Id`) |
| `GET` | `/api/v1/workflows` / `/{id}` | List workflows or inspect DAG nodes & edges |
| `GET` | `/api/v1/jobs` / `/{id}` | Filter jobs or inspect attempts & transition audit trail |
| `POST` | `/api/v1/jobs/{id}/claim` | Fenced worker claim (`DISPATCHED -> RUNNING`) |
| `POST` | `/api/v1/jobs/{id}/lease/renew` | Renew active execution lease |
| `POST` | `/api/v1/jobs/{id}/complete` | Fenced completion & downstream DAG unlock |
| `POST` | `/api/v1/jobs/{id}/fail` | Transient exponential backoff retry or terminal DLQ quarantine |
| `POST` | `/api/v1/jobs/{id}/cancel` | Cancel active or pending job |
| `POST` | `/api/v1/workers/register` | Register worker capabilities & capacity |
| `POST` | `/api/v1/workers/{id}/heartbeat` | Update worker heartbeat & active load |
| `POST` | `/api/v1/workers/{id}/drain` | Initiate graceful drain |
| `GET` | `/api/v1/dlq` | Inspect quarantined dead-letter records |
| `POST` | `/api/v1/dlq/{id}/replay` | Replay dead-letter job back to `PENDING` |
| `GET` | `/api/v1/cluster/overview` | Cluster KPIs, workers, queues, and outbox lag |
| `GET` | `/api/v1/events/stream` | Real-time Server-Sent Events (SSE) stream |

## Quick Start
```bash
make infra-up    # Start PostgreSQL, Redis, Kafka (KRaft), Prometheus, Grafana
make verify      # Compile with -Werror, Checkstyle, and run JUnit 5 tests
make ui-dev      # Launch operational console on http://localhost:5173
```

See [docs/runbooks.md](docs/runbooks.md) for full multi-worker startup and fault-injection walkthroughs.

## Documentation
- [Domain Ontology](docs/domain-ontology.md)
- [Architecture & Failure Modes](docs/architecture.md)
- [Operational Runbooks](docs/runbooks.md)
- [Architecture Decision Records](docs/adr/)
