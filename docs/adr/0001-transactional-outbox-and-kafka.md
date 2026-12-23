# ADR-0001: Transactional Outbox Pattern with Apache Kafka

## Status
Accepted

## Context
Updating job state in PostgreSQL and publishing a dispatch message to Kafka cannot participate in a single distributed 2PC transaction. A dual write risks silent divergence:
- Publishing before commit leaks phantom jobs on rollback.
- Publishing after commit loses messages if the process crashes between commit and broker ACK.

## Decision
Use the **Transactional Outbox** pattern:
- Every domain mutation requiring Kafka publication inserts an `outbox_events` row in the **same PostgreSQL transaction**.
- A dedicated `OutboxRelay` polls unpublished rows using `FOR UPDATE SKIP LOCKED`, publishes to Kafka with `enable.idempotence=true` and `acks=all`, and marks rows `PUBLISHED`.
- Consumers deduplicate by `eventId` and guard mutations with `fencingToken`.

## Consequences
- Zero lost dispatch events on process crash.
- At-least-once delivery semantics (safe due to fenced, idempotent consumers).
- Small relay polling lag (configurable, default 100ms), negligible compared to job execution times.
