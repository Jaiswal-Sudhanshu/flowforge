-- FlowForge Canonical Schema v1
-- Matches docs/domain-ontology.md invariants and state machines.

CREATE TABLE queue_policies (
    queue_name                 VARCHAR(128) PRIMARY KEY,
    max_global_concurrency     INTEGER NOT NULL CHECK (max_global_concurrency > 0),
    max_per_tenant_concurrency INTEGER NOT NULL CHECK (max_per_tenant_concurrency > 0),
    default_priority           VARCHAR(16) NOT NULL CHECK (default_priority IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    updated_at                 TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO queue_policies (queue_name, max_global_concurrency, max_per_tenant_concurrency, default_priority)
VALUES
    ('default', 64, 16, 'NORMAL'),
    ('critical-payments', 32, 8, 'CRITICAL'),
    ('media-pipeline', 24, 6, 'HIGH'),
    ('analytics-batch', 16, 4, 'LOW')
ON CONFLICT (queue_name) DO NOTHING;

CREATE TABLE workflows (
    id              UUID PRIMARY KEY,
    tenant_id       VARCHAR(128) NOT NULL,
    name            VARCHAR(256) NOT NULL,
    version         INTEGER NOT NULL DEFAULT 1 CHECK (version > 0),
    idempotency_key VARCHAR(256),
    status          VARCHAR(32) NOT NULL CHECK (
        status IN ('PENDING', 'RUNNING', 'COMPLETED', 'PARTIALLY_FAILED', 'FAILED', 'CANCELLED')
    ),
    correlation_id  VARCHAR(128) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uq_workflows_tenant_idempotency
    ON workflows (tenant_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_workflows_status_created
    ON workflows (status, created_at DESC);

CREATE TABLE jobs (
    id                 UUID PRIMARY KEY,
    workflow_id        UUID NOT NULL REFERENCES workflows (id) ON DELETE CASCADE,
    tenant_id          VARCHAR(128) NOT NULL,
    job_key            VARCHAR(128) NOT NULL,
    job_type           VARCHAR(128) NOT NULL,
    queue_name         VARCHAR(128) NOT NULL,
    priority           VARCHAR(16) NOT NULL CHECK (priority IN ('CRITICAL', 'HIGH', 'NORMAL', 'LOW')),
    status             VARCHAR(32) NOT NULL CHECK (
        status IN ('BLOCKED', 'PENDING', 'DISPATCHED', 'RUNNING', 'RETRY_SCHEDULED', 'SUCCEEDED', 'DEAD_LETTERED', 'CANCELLED')
    ),
    payload_json       JSONB NOT NULL DEFAULT '{}'::jsonb,
    result_json        JSONB,
    concurrency_key    VARCHAR(256),
    attempt_count      INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    max_attempts       INTEGER NOT NULL DEFAULT 4 CHECK (max_attempts BETWEEN 1 AND 25),
    initial_backoff_ms BIGINT NOT NULL DEFAULT 2000 CHECK (initial_backoff_ms > 0),
    max_backoff_ms     BIGINT NOT NULL DEFAULT 300000 CHECK (max_backoff_ms >= initial_backoff_ms),
    backoff_multiplier DOUBLE PRECISION NOT NULL DEFAULT 2.0 CHECK (backoff_multiplier >= 1.0),
    full_jitter        BOOLEAN NOT NULL DEFAULT TRUE,
    timeout_ms         BIGINT NOT NULL DEFAULT 60000 CHECK (timeout_ms > 0),
    fencing_token      BIGINT NOT NULL DEFAULT 0 CHECK (fencing_token >= 0),
    assigned_worker_id VARCHAR(128),
    next_retry_at      TIMESTAMPTZ,
    enqueued_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    started_at         TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    last_error_code    VARCHAR(128),
    last_error_message TEXT,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (workflow_id, job_key)
);

CREATE INDEX idx_jobs_schedulable
    ON jobs (status, enqueued_at ASC)
    WHERE status = 'PENDING';

CREATE INDEX idx_jobs_retry_due
    ON jobs (next_retry_at ASC)
    WHERE status = 'RETRY_SCHEDULED';

CREATE INDEX idx_jobs_workflow
    ON jobs (workflow_id);

CREATE INDEX idx_jobs_active_worker
    ON jobs (assigned_worker_id)
    WHERE status IN ('DISPATCHED', 'RUNNING');

CREATE INDEX idx_jobs_active_queue_tenant
    ON jobs (queue_name, tenant_id)
    WHERE status IN ('DISPATCHED', 'RUNNING');

CREATE TABLE job_dependencies (
    job_id           UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    depends_on_job_id UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    PRIMARY KEY (job_id, depends_on_job_id),
    CHECK (job_id <> depends_on_job_id)
);

CREATE INDEX idx_job_dependencies_upstream
    ON job_dependencies (depends_on_job_id);

CREATE TABLE worker_nodes (
    worker_id           VARCHAR(128) PRIMARY KEY,
    hostname            VARCHAR(256) NOT NULL,
    port                INTEGER NOT NULL CHECK (port BETWEEN 1 AND 65535),
    supported_job_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    queue_affinities    JSONB NOT NULL DEFAULT '[]'::jsonb,
    max_concurrency     INTEGER NOT NULL CHECK (max_concurrency > 0),
    active_concurrency  INTEGER NOT NULL DEFAULT 0 CHECK (active_concurrency >= 0),
    status              VARCHAR(32) NOT NULL CHECK (
        status IN ('REGISTERING', 'HEALTHY', 'SUSPECT', 'DRAINING', 'DEAD')
    ),
    registered_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_heartbeat_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_workers_heartbeat
    ON worker_nodes (status, last_heartbeat_at ASC);

CREATE TABLE job_attempts (
    id             UUID PRIMARY KEY,
    job_id         UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    attempt_number INTEGER NOT NULL CHECK (attempt_number > 0),
    worker_id      VARCHAR(128) NOT NULL,
    fencing_token  BIGINT NOT NULL CHECK (fencing_token > 0),
    outcome        VARCHAR(32) NOT NULL CHECK (
        outcome IN ('RUNNING', 'SUCCEEDED', 'FAILED_TRANSIENT', 'FAILED_TERMINAL', 'LEASE_EXPIRED', 'FENCED_OUT', 'CANCELLED')
    ),
    error_code     VARCHAR(128),
    error_message  TEXT,
    duration_ms    BIGINT,
    started_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at    TIMESTAMPTZ,
    UNIQUE (job_id, attempt_number)
);

CREATE INDEX idx_job_attempts_job
    ON job_attempts (job_id, attempt_number DESC);

CREATE TABLE execution_leases (
    id            UUID PRIMARY KEY,
    job_id        UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    worker_id     VARCHAR(128) NOT NULL,
    fencing_token BIGINT NOT NULL CHECK (fencing_token > 0),
    acquired_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ NOT NULL,
    released_at   TIMESTAMPTZ
);

CREATE UNIQUE INDEX uq_execution_leases_active_job
    ON execution_leases (job_id)
    WHERE released_at IS NULL;

CREATE INDEX idx_execution_leases_expiry
    ON execution_leases (expires_at ASC)
    WHERE released_at IS NULL;

CREATE TABLE dead_letter_records (
    id            UUID PRIMARY KEY,
    job_id        UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    workflow_id   UUID NOT NULL REFERENCES workflows (id) ON DELETE CASCADE,
    tenant_id     VARCHAR(128) NOT NULL,
    job_type      VARCHAR(128) NOT NULL,
    queue_name    VARCHAR(128) NOT NULL,
    payload_json  JSONB NOT NULL DEFAULT '{}'::jsonb,
    failure_class VARCHAR(16) NOT NULL CHECK (failure_class IN ('TRANSIENT', 'TERMINAL')),
    error_code    VARCHAR(128) NOT NULL,
    error_message TEXT,
    total_attempts INTEGER NOT NULL CHECK (total_attempts >= 0),
    replay_count  INTEGER NOT NULL DEFAULT 0 CHECK (replay_count >= 0),
    quarantined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    replayed_at   TIMESTAMPTZ,
    replayed_by   VARCHAR(128)
);

CREATE INDEX idx_dlq_quarantined
    ON dead_letter_records (quarantined_at DESC);

CREATE TABLE outbox_events (
    id             UUID PRIMARY KEY,
    topic          VARCHAR(256) NOT NULL,
    partition_key  VARCHAR(256) NOT NULL,
    event_type     VARCHAR(128) NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1,
    aggregate_type VARCHAR(32) NOT NULL,
    aggregate_id   VARCHAR(128) NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    fencing_token  BIGINT,
    payload_json   JSONB NOT NULL,
    status         VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    retry_count    INTEGER NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    last_error     TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at   TIMESTAMPTZ
);

CREATE INDEX idx_outbox_pending
    ON outbox_events (created_at ASC)
    WHERE status = 'PENDING';

CREATE TABLE state_transitions (
    id             UUID PRIMARY KEY,
    entity_type    VARCHAR(32) NOT NULL,
    entity_id      VARCHAR(128) NOT NULL,
    from_state     VARCHAR(32),
    to_state       VARCHAR(32) NOT NULL,
    reason         TEXT NOT NULL,
    actor          VARCHAR(128) NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    occurred_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_state_transitions_entity
    ON state_transitions (entity_type, entity_id, occurred_at ASC);
