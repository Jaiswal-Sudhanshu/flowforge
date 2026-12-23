# FlowForge

**Distributed Workflow Execution Platform** engineered with Java 21, Spring Boot 3.4, Apache Kafka (KRaft), PostgreSQL 16, Redis 7, Prometheus/Grafana, and a real-time operational console.

## Architecture Highlights
- **Formal Domain Ontology & State Machine** ([docs/domain-ontology.md](docs/domain-ontology.md)) — pure Java 21 domain kernel enforcing every legal job and worker transition.
- **Transactional Outbox + Kafka** ([ADR-0001](docs/adr/0001-transactional-outbox-and-kafka.md)) — eliminates dual writes between PostgreSQL and Kafka.
- **Monotonic Fencing Tokens & Heartbeat Leases** ([ADR-0002](docs/adr/0002-fencing-tokens-and-heartbeat-leases.md)) — prevents split-brain completions from zombie workers.
- **Priority Scheduling with Aging** ([ADR-0003](docs/adr/0003-priority-scheduling-and-aging.md)) — `CRITICAL`, `HIGH`, `NORMAL`, and `LOW` tiers with bounded starvation prevention.
- **Atomic Redis Lua Concurrency Gates** ([ADR-0004](docs/adr/0004-redis-concurrency-gates-and-lua.md)) — race-free global and per-tenant concurrency limits.
- **Exponential Backoff + Full Jitter & DLQ** — transient retries without thundering herds; immediate poison-pill quarantine and one-click replay.

## Modules
| Module | Responsibility |
|---|---|
| `flowforge-domain` | Pure Java 21 domain model, sealed events, state machines, DAG validator, backoff calculator |
| `flowforge-persistence` | PostgreSQL schema (Flyway), JDBC/JPA repositories, transactional outbox store |
| `flowforge-messaging` | Kafka topic contracts, event envelopes, idempotent outbox relay, Redis Lua concurrency gates |
| `flowforge-control-plane` | REST API, OpenAPI, priority scheduler, stale-worker reaper, DLQ replay, SSE stream |
| `flowforge-worker` | Dynamic registration, heartbeat lease renewal, handler execution, backoff reporting, graceful drain |
| `flowforge-ui` | Real-time operational console (Vite + React + custom Vanilla CSS design system) |

## Quick Start
```bash
make infra-up    # Start PostgreSQL, Redis, Kafka (KRaft), Prometheus, Grafana
make verify      # Build, Checkstyle, and run tests
```

## Documentation
- [Domain Ontology](docs/domain-ontology.md)
- [Architecture & Failure Modes](docs/architecture.md)
- [Architecture Decision Records](docs/adr/)
