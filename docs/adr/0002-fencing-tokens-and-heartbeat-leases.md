# ADR-0002: Monotonic Fencing Tokens & Heartbeat Leases

## Status
Accepted

## Context
Heartbeat timeouts alone cannot guarantee mutual exclusion. A worker experiencing a long stop-the-world GC pause or transient network partition can appear dead, have its job requeued to Worker B, and later wake up and overwrite Worker B's valid result.

## Decision
Combine **time-bounded execution leases** with **strictly monotonic fencing tokens**:
- Every dispatch increments `jobs.fencing_token` in PostgreSQL atomically.
- Every worker claim, heartbeat renewal, completion, and failure report MUST present its `fencingToken`.
- Control-plane updates execute conditional SQL: `WHERE id = :id AND fencing_token = :token AND status = 'RUNNING'`.
- Zero affected rows triggers `409 Conflict`, fencing out the stale worker.

## Consequences
- Eliminates split-brain completion races under partitions or GC pauses.
- Requires workers to treat `409 Conflict` on commit/renewal as an immediate abort signal.
