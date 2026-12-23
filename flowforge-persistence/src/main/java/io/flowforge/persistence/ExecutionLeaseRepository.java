package io.flowforge.persistence;

import io.flowforge.domain.model.ExecutionLease;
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
 * PostgreSQL repository for fenced {@link ExecutionLease} records.
 */
@Repository
public class ExecutionLeaseRepository {
    private static final RowMapper<ExecutionLease> ROW_MAPPER = ExecutionLeaseRepository::mapRow;

    private final JdbcClient jdbcClient;

    public ExecutionLeaseRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void acquire(ExecutionLease lease) {
        jdbcClient.sql("""
                UPDATE execution_leases SET released_at = :now
                WHERE job_id = :jobId AND released_at IS NULL
                """)
                .param("jobId", lease.jobId())
                .param("now", Timestamp.from(lease.acquiredAt()))
                .update();

        jdbcClient.sql("""
                INSERT INTO execution_leases (
                    id, job_id, worker_id, fencing_token, acquired_at, expires_at
                ) VALUES (
                    :id, :jobId, :workerId, :fencingToken, :acquiredAt, :expiresAt
                )
                """)
                .param("id", lease.id())
                .param("jobId", lease.jobId())
                .param("workerId", lease.workerId())
                .param("fencingToken", lease.fencingToken())
                .param("acquiredAt", Timestamp.from(lease.acquiredAt()))
                .param("expiresAt", Timestamp.from(lease.expiresAt()))
                .update();
    }

    public int renew(UUID jobId, String workerId, long fencingToken, Instant newExpiresAt) {
        return jdbcClient.sql("""
                UPDATE execution_leases
                SET expires_at = :newExpiresAt
                WHERE job_id = :jobId
                  AND worker_id = :workerId
                  AND fencing_token = :fencingToken
                  AND released_at IS NULL
                """)
                .param("jobId", jobId)
                .param("workerId", workerId)
                .param("fencingToken", fencingToken)
                .param("newExpiresAt", Timestamp.from(newExpiresAt))
                .update();
    }

    public void release(UUID jobId, long fencingToken, Instant releasedAt) {
        jdbcClient.sql("""
                UPDATE execution_leases
                SET released_at = :releasedAt
                WHERE job_id = :jobId AND fencing_token = :fencingToken AND released_at IS NULL
                """)
                .param("jobId", jobId)
                .param("fencingToken", fencingToken)
                .param("releasedAt", Timestamp.from(releasedAt))
                .update();
    }

    public List<ExecutionLease> findExpiredActive(Instant now) {
        return jdbcClient.sql("""
                SELECT id, job_id, worker_id, fencing_token, acquired_at, expires_at, released_at
                FROM execution_leases
                WHERE released_at IS NULL AND expires_at <= :now
                ORDER BY expires_at ASC
                """)
                .param("now", Timestamp.from(now))
                .query(ROW_MAPPER)
                .list();
    }

    private static ExecutionLease mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp released = rs.getTimestamp("released_at");
        return new ExecutionLease(
                rs.getObject("id", UUID.class),
                rs.getObject("job_id", UUID.class),
                rs.getString("worker_id"),
                rs.getLong("fencing_token"),
                rs.getTimestamp("acquired_at").toInstant(),
                rs.getTimestamp("expires_at").toInstant(),
                released == null ? null : released.toInstant()
        );
    }
}
