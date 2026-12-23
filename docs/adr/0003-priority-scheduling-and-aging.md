# ADR-0003: Priority Scheduling with Aging & Starvation Guard

## Status
Accepted

## Context
Strict priority queues starve `LOW` priority jobs during sustained `HIGH`/`NORMAL` traffic. Conversely, naive round-robin ignores urgent SLAs.

## Decision
Use **tiered Kafka topics** (`critical`, `high`, `normal`, `low`) paired with **effective priority aging** in the PostgreSQL scheduler:
- `effectiveScore = baseWeight + min(maxAgingBonus, waitSeconds * agingRatePerSecond)`
- `CRITICAL (100)` retains strict precedence over aged lower tiers (`maxAgingBonus = 40`, so `LOW (25)` can climb to `65`, overtaking fresh `NORMAL (50)` without ever pre-empting `CRITICAL (100)`).
- Workers poll Kafka priority tiers using weighted dispatch quotas (`8 : 4 : 2 : 1`) so lower tiers always receive guaranteed progress.

## Consequences
- Urgent jobs meet tight dispatch SLOs.
- Low-priority batch jobs make provable forward progress under heavy load.
