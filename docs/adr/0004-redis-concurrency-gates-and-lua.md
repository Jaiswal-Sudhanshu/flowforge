# ADR-0004: Atomic Redis Lua Concurrency Gates

## Status
Accepted

## Context
Checking queue and tenant concurrency limits with separate `GET` + `INCR` calls creates race conditions when multiple scheduler instances dispatch concurrently, allowing burst overshoots above configured limits.

## Decision
Enforce concurrency quotas via **atomic Redis Lua scripts**:
- `acquire_slot.lua` checks both `global` and `tenant` counters against their caps and increments both atomically, returning `1` (acquired) or `0` (saturated).
- `release_slot.lua` decrements counters safely with a floor of `0` and cleans up per-job marker keys idempotently so double-release cannot corrupt counts.
- PostgreSQL remains the source of truth; on Redis unavailability or reconciliation sweeps, counters are recalculated from active `DISPATCHED`/`RUNNING` rows.

## Consequences
- Sub-millisecond, race-free distributed concurrency control across multiple control-plane replicas.
- Graceful degradation and automatic reconciliation if Redis restarts.
