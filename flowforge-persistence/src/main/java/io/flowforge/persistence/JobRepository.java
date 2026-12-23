package io.flowforge.persistence;

import io.flowforge.domain.model.Job;
import io.flowforge.domain.model.JobStatus;
import io.flowforge.domain.model.PriorityTier;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL repository for {@link Job} entities with fenced conditional transitions
 * and SKIP LOCKED scheduling support.
 */
@Repository
public class JobRepository {
    private static final RowMapper<Job> ROW_MAPPER = JobRepository::mapRow;
    private static final String SELECT_COLUMNS = """
            id, workflow_id, tenant_id, job_key, job_type, queue_name, priority, status,
            payload_json::text, result_json::text, concurrency_key, attempt_count, max_attempts,
            initial_backoff_ms, max_backoff_ms, backoff_multiplier, full_jitter, timeout_ms,
            fencing_token, assigned_worker_id, next_retry_at, enqueued_at, started_at,
            completed_at, last_error_code, last_error_message, created_at, updated_at
            """;

    private final JdbcClient jdbcClient;

    public JobRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(Job job) {
        jdbcClient.sql("""
                INSERT INTO jobs (
                    id, workflow_id, tenant_id, job_key, job_type, queue_name, priority, status,
                    payload_json, concurrency_key, attempt_count, max_attempts,
                    initial_backoff_ms, max_backoff_ms, backoff_multiplier, full_jitter, timeout_ms,
                    fencing_token, enqueued_at, created_at, updated_at
                ) VALUES (
                    :id, :workflowId, :tenantId, :jobKey, :jobType, :queueName, :priority, :status,
                    CAST(:payloadJson AS jsonb), :concurrencyKey, :attemptCount, :maxAttempts,
                    :initialBackoffMs, :maxBackoffMs, :backoffMultiplier, :fullJitter, :timeoutMs,
                    :fencingToken, :enqueuedAt, :createdAt, :updatedAt
                )
                """)
                .param("id", job.id())
                .param("workflowId", job.workflowId())
                .param("tenantId", job.tenantId())
                .param("jobKey", job.jobKey())
                .param("jobType", job.jobType())
                .param("queueName", job.queueName())
                .param("priority", job.priority().name())
                .param("status", job.status().name())
                .param("payloadJson", job.payloadJson())
                .param("concurrencyKey", job.concurrencyKey())
                .param("attemptCount", job.attemptCount())
                .param("maxAttempts", job.maxAttempts())
                .param("initialBackoffMs", job.initialBackoffMs())
                .param("maxBackoffMs", job.maxBackoffMs())
                .param("backoffMultiplier", job.backoffMultiplier())
                .param("fullJitter", job.fullJitter())
                .param("timeoutMs", job.timeoutMs())
                .param("fencingToken", job.fencingToken())
                .param("enqueuedAt", Timestamp.from(job.enqueuedAt()))
                .param("createdAt", Timestamp.from(job.createdAt()))
                .param("updatedAt", Timestamp.from(job.updatedAt()))
                .update();
    }

    public void insertDependency(UUID jobId, UUID dependsOnJobId) {
        jdbcClient.sql("""
                INSERT INTO job_dependencies (job_id, depends_on_job_id)
                VALUES (:jobId, :dependsOnJobId)
                ON CONFLICT DO NOTHING
                """)
                .param("jobId", jobId)
                .param("dependsOnJobId", dependsOnJobId)
                .update();
    }

    public List<JobDependencyEdge> findDependenciesByWorkflow(UUID workflowId) {
        return jdbcClient.sql("""
                SELECT d.job_id, d.depends_on_job_id
                FROM job_dependencies d
                JOIN jobs j ON j.id = d.job_id
                WHERE j.workflow_id = :workflowId
                """)
                .param("workflowId", workflowId)
                .query((rs, rowNum) -> new JobDependencyEdge(
                        rs.getObject("job_id", UUID.class),
                        rs.getObject("depends_on_job_id", UUID.class)
                ))
                .list();
    }

    public Optional<Job> findById(UUID id) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + " FROM jobs WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<Job> findByWorkflowId(UUID workflowId) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + " FROM jobs WHERE workflow_id = :workflowId ORDER BY created_at ASC")
                .param("workflowId", workflowId)
                .query(ROW_MAPPER)
                .list();
    }

    public List<Job> findRecent(int limit, JobStatus status, String queueName) {
        StringBuilder sql = new StringBuilder("SELECT ").append(SELECT_COLUMNS).append(" FROM jobs WHERE 1=1");
        if (status != null) {
            sql.append(" AND status = :status");
        }
        if (queueName != null && !queueName.isBlank()) {
            sql.append(" AND queue_name = :queueName");
        }
        sql.append(" ORDER BY updated_at DESC LIMIT :limit");

        JdbcClient.StatementSpec stmt = jdbcClient.sql(sql.toString()).param("limit", limit);
        if (status != null) {
            stmt = stmt.param("status", status.name());
        }
        if (queueName != null && !queueName.isBlank()) {
            stmt = stmt.param("queueName", queueName);
        }
        return stmt.query(ROW_MAPPER).list();
    }

    public List<Job> lockPendingCandidates(int batchSize) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + """
                FROM jobs
                WHERE status = 'PENDING'
                ORDER BY
                    (CASE priority
                        WHEN 'CRITICAL' THEN 100
                        WHEN 'HIGH' THEN 75
                        WHEN 'NORMAL' THEN 50
                        ELSE 25
                     END + LEAST(40.0, GREATEST(0.0, EXTRACT(EPOCH FROM (NOW() - enqueued_at)) * 0.1))) DESC,
                    enqueued_at ASC
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
                """)
                .param("batchSize", batchSize)
                .query(ROW_MAPPER)
                .list();
    }

    public long markDispatchedIncrementingToken(UUID jobId, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'DISPATCHED',
                    fencing_token = fencing_token + 1,
                    updated_at = :now
                WHERE id = :id AND status = 'PENDING'
                RETURNING fencing_token
                """)
                .param("id", jobId)
                .param("now", Timestamp.from(now))
                .query(Long.class)
                .single();
    }

    public int claimForExecution(UUID jobId, long fencingToken, String workerId, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'RUNNING',
                    assigned_worker_id = :workerId,
                    attempt_count = attempt_count + 1,
                    started_at = :now,
                    updated_at = :now
                WHERE id = :id
                  AND status = 'DISPATCHED'
                  AND fencing_token = :fencingToken
                """)
                .param("id", jobId)
                .param("workerId", workerId)
                .param("fencingToken", fencingToken)
                .param("now", Timestamp.from(now))
                .update();
    }

    public int markSucceeded(UUID jobId, long fencingToken, String resultJson, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'SUCCEEDED',
                    result_json = CAST(:resultJson AS jsonb),
                    completed_at = :now,
                    last_error_code = NULL,
                    last_error_message = NULL,
                    updated_at = :now
                WHERE id = :id
                  AND status = 'RUNNING'
                  AND fencing_token = :fencingToken
                """)
                .param("id", jobId)
                .param("fencingToken", fencingToken)
                .param("resultJson", (resultJson == null || resultJson.isBlank()) ? "{}" : resultJson)
                .param("now", Timestamp.from(now))
                .update();
    }

    public int markRetryScheduled(
            UUID jobId,
            long fencingToken,
            Instant nextRetryAt,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'RETRY_SCHEDULED',
                    assigned_worker_id = NULL,
                    next_retry_at = :nextRetryAt,
                    last_error_code = :errorCode,
                    last_error_message = :errorMessage,
                    updated_at = :now
                WHERE id = :id
                  AND status = 'RUNNING'
                  AND fencing_token = :fencingToken
                """)
                .param("id", jobId)
                .param("fencingToken", fencingToken)
                .param("nextRetryAt", Timestamp.from(nextRetryAt))
                .param("errorCode", errorCode)
                .param("errorMessage", errorMessage)
                .param("now", Timestamp.from(now))
                .update();
    }

    public int markDeadLettered(
            UUID jobId,
            long fencingToken,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'DEAD_LETTERED',
                    assigned_worker_id = NULL,
                    completed_at = :now,
                    last_error_code = :errorCode,
                    last_error_message = :errorMessage,
                    updated_at = :now
                WHERE id = :id
                  AND status = 'RUNNING'
                  AND fencing_token = :fencingToken
                """)
                .param("id", jobId)
                .param("fencingToken", fencingToken)
                .param("errorCode", errorCode)
                .param("errorMessage", errorMessage)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<Job> lockDueRetries(Instant now, int batchSize) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + """
                FROM jobs
                WHERE status = 'RETRY_SCHEDULED' AND next_retry_at <= :now
                ORDER BY next_retry_at ASC
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
                """)
                .param("now", Timestamp.from(now))
                .param("batchSize", batchSize)
                .query(ROW_MAPPER)
                .list();
    }

    public void promoteRetryToPending(UUID jobId, Instant now) {
        jdbcClient.sql("""
                UPDATE jobs
                SET status = 'PENDING',
                    next_retry_at = NULL,
                    enqueued_at = :now,
                    updated_at = :now
                WHERE id = :id AND status = 'RETRY_SCHEDULED'
                """)
                .param("id", jobId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public int requeueFromWorker(UUID jobId, String reason, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'PENDING',
                    assigned_worker_id = NULL,
                    fencing_token = fencing_token + 1,
                    last_error_code = 'WORKER_REQUEUED',
                    last_error_message = :reason,
                    enqueued_at = :now,
                    updated_at = :now
                WHERE id = :id AND status IN ('DISPATCHED', 'RUNNING')
                """)
                .param("id", jobId)
                .param("reason", reason)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<Job> findActiveByWorker(String workerId) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + """
                FROM jobs
                WHERE assigned_worker_id = :workerId AND status IN ('DISPATCHED', 'RUNNING')
                """)
                .param("workerId", workerId)
                .query(ROW_MAPPER)
                .list();
    }

    public int replayDeadLettered(UUID jobId, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'PENDING',
                    attempt_count = 0,
                    assigned_worker_id = NULL,
                    next_retry_at = NULL,
                    completed_at = NULL,
                    enqueued_at = :now,
                    fencing_token = fencing_token + 1,
                    updated_at = :now
                WHERE id = :id AND status = 'DEAD_LETTERED'
                """)
                .param("id", jobId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public int cancelJob(UUID jobId, Instant now) {
        return jdbcClient.sql("""
                UPDATE jobs
                SET status = 'CANCELLED',
                    assigned_worker_id = NULL,
                    completed_at = :now,
                    updated_at = :now
                WHERE id = :id AND status IN ('BLOCKED', 'PENDING', 'DISPATCHED', 'RETRY_SCHEDULED', 'RUNNING')
                """)
                .param("id", jobId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<Job> findReadyDownstreamJobs(UUID completedUpstreamJobId) {
        return jdbcClient.sql("SELECT " + SELECT_COLUMNS + """
                FROM jobs j
                WHERE j.status = 'BLOCKED'
                  AND EXISTS (
                      SELECT 1 FROM job_dependencies d
                      WHERE d.job_id = j.id AND d.depends_on_job_id = :upstreamId
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM job_dependencies d
                      JOIN jobs up ON up.id = d.depends_on_job_id
                      WHERE d.job_id = j.id AND up.status <> 'SUCCEEDED'
                  )
                FOR UPDATE SKIP LOCKED
                """)
                .param("upstreamId", completedUpstreamJobId)
                .query(ROW_MAPPER)
                .list();
    }

    public void unblockToPending(UUID jobId, Instant now) {
        jdbcClient.sql("""
                UPDATE jobs
                SET status = 'PENDING', enqueued_at = :now, updated_at = :now
                WHERE id = :id AND status = 'BLOCKED'
                """)
                .param("id", jobId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<JobStatus> findStatusesByWorkflow(UUID workflowId) {
        return jdbcClient.sql("SELECT status FROM jobs WHERE workflow_id = :workflowId")
                .param("workflowId", workflowId)
                .query((rs, rowNum) -> JobStatus.valueOf(rs.getString("status")))
                .list();
    }

    public Map<JobStatus, Long> countByStatus() {
        EnumMap<JobStatus, Long> result = new EnumMap<>(JobStatus.class);
        for (JobStatus s : JobStatus.values()) {
            result.put(s, 0L);
        }
        jdbcClient.sql("SELECT status, COUNT(*) AS cnt FROM jobs GROUP BY status")
                .query((rs, rowNum) -> {
                    result.put(JobStatus.valueOf(rs.getString("status")), rs.getLong("cnt"));
                    return null;
                })
                .list();
        return result;
    }

    public long countActiveByQueue(String queueName) {
        return jdbcClient.sql("""
                SELECT COUNT(*) FROM jobs
                WHERE queue_name = :queueName AND status IN ('DISPATCHED', 'RUNNING')
                """)
                .param("queueName", queueName)
                .query(Long.class)
                .single();
    }

    public long countActiveByQueueAndTenant(String queueName, String tenantId) {
        return jdbcClient.sql("""
                SELECT COUNT(*) FROM jobs
                WHERE queue_name = :queueName AND tenant_id = :tenantId AND status IN ('DISPATCHED', 'RUNNING')
                """)
                .param("queueName", queueName)
                .param("tenantId", tenantId)
                .query(Long.class)
                .single();
    }

    public record JobDependencyEdge(UUID jobId, UUID dependsOnJobId) {
    }

    private static Job mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp nextRetry = rs.getTimestamp("next_retry_at");
        Timestamp started = rs.getTimestamp("started_at");
        Timestamp completed = rs.getTimestamp("completed_at");
        return new Job(
                rs.getObject("id", UUID.class),
                rs.getObject("workflow_id", UUID.class),
                rs.getString("tenant_id"),
                rs.getString("job_key"),
                rs.getString("job_type"),
                rs.getString("queue_name"),
                PriorityTier.valueOf(rs.getString("priority")),
                JobStatus.valueOf(rs.getString("status")),
                rs.getString("payload_json"),
                rs.getString("result_json"),
                rs.getString("concurrency_key"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                rs.getLong("initial_backoff_ms"),
                rs.getLong("max_backoff_ms"),
                rs.getDouble("backoff_multiplier"),
                rs.getBoolean("full_jitter"),
                rs.getLong("timeout_ms"),
                rs.getLong("fencing_token"),
                rs.getString("assigned_worker_id"),
                nextRetry == null ? null : nextRetry.toInstant(),
                rs.getTimestamp("enqueued_at").toInstant(),
                started == null ? null : started.toInstant(),
                completed == null ? null : completed.toInstant(),
                rs.getString("last_error_code"),
                rs.getString("last_error_message"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
