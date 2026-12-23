package io.flowforge.persistence;

import io.flowforge.domain.model.AttemptOutcome;
import io.flowforge.domain.model.JobAttempt;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * PostgreSQL repository for immutable {@link JobAttempt} execution records.
 */
@Repository
public class JobAttemptRepository {
    private static final RowMapper<JobAttempt> ROW_MAPPER = JobAttemptRepository::mapRow;

    private final JdbcClient jdbcClient;

    public JobAttemptRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(JobAttempt attempt) {
        jdbcClient.sql("""
                INSERT INTO job_attempts (
                    id, job_id, attempt_number, worker_id, fencing_token,
                    outcome, started_at
                ) VALUES (
                    :id, :jobId, :attemptNumber, :workerId, :fencingToken,
                    :outcome, :startedAt
                )
                """)
                .param("id", attempt.id())
                .param("jobId", attempt.jobId())
                .param("attemptNumber", attempt.attemptNumber())
                .param("workerId", attempt.workerId())
                .param("fencingToken", attempt.fencingToken())
                .param("outcome", attempt.outcome().name())
                .param("startedAt", Timestamp.from(attempt.startedAt()))
                .update();
    }

    public void completeLatestByFencingToken(
            UUID jobId,
            long fencingToken,
            AttemptOutcome outcome,
            String errorCode,
            String errorMessage,
            Long durationMs,
            Instant finishedAt
    ) {
        jdbcClient.sql("""
                UPDATE job_attempts
                SET outcome = :outcome,
                    error_code = :errorCode,
                    error_message = :errorMessage,
                    duration_ms = :durationMs,
                    finished_at = :finishedAt
                WHERE job_id = :jobId AND fencing_token = :fencingToken AND outcome = 'RUNNING'
                """)
                .param("jobId", jobId)
                .param("fencingToken", fencingToken)
                .param("outcome", outcome.name())
                .param("errorCode", errorCode)
                .param("errorMessage", errorMessage)
                .param("durationMs", durationMs)
                .param("finishedAt", Timestamp.from(finishedAt))
                .update();
    }

    public List<JobAttempt> findByJobId(UUID jobId) {
        return jdbcClient.sql("""
                SELECT id, job_id, attempt_number, worker_id, fencing_token,
                       outcome, error_code, error_message, duration_ms, started_at, finished_at
                FROM job_attempts
                WHERE job_id = :jobId
                ORDER BY attempt_number DESC
                """)
                .param("jobId", jobId)
                .query(ROW_MAPPER)
                .list();
    }

    private static JobAttempt mapRow(ResultSet rs, int rowNum) throws SQLException {
        long duration = rs.getLong("duration_ms");
        Long durationMs = rs.wasNull() ? null : duration;
        Timestamp finished = rs.getTimestamp("finished_at");
        return new JobAttempt(
                rs.getObject("id", UUID.class),
                rs.getObject("job_id", UUID.class),
                rs.getInt("attempt_number"),
                rs.getString("worker_id"),
                rs.getLong("fencing_token"),
                AttemptOutcome.valueOf(rs.getString("outcome")),
                rs.getString("error_code"),
                rs.getString("error_message"),
                durationMs,
                rs.getTimestamp("started_at").toInstant(),
                finished == null ? null : finished.toInstant()
        );
    }
}
