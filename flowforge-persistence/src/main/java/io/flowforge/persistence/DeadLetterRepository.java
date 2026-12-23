package io.flowforge.persistence;

import io.flowforge.domain.model.DeadLetterRecord;
import io.flowforge.domain.model.FailureClass;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL repository for quarantined {@link DeadLetterRecord} entries.
 */
@Repository
public class DeadLetterRepository {
    private static final RowMapper<DeadLetterRecord> ROW_MAPPER = DeadLetterRepository::mapRow;

    private final JdbcClient jdbcClient;

    public DeadLetterRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(DeadLetterRecord record) {
        jdbcClient.sql("""
                INSERT INTO dead_letter_records (
                    id, job_id, workflow_id, tenant_id, job_type, queue_name,
                    payload_json, failure_class, error_code, error_message,
                    total_attempts, replay_count, quarantined_at
                ) VALUES (
                    :id, :jobId, :workflowId, :tenantId, :jobType, :queueName,
                    CAST(:payloadJson AS jsonb), :failureClass, :errorCode, :errorMessage,
                    :totalAttempts, :replayCount, :quarantinedAt
                )
                """)
                .param("id", record.id())
                .param("jobId", record.jobId())
                .param("workflowId", record.workflowId())
                .param("tenantId", record.tenantId())
                .param("jobType", record.jobType())
                .param("queueName", record.queueName())
                .param("payloadJson", record.payloadJson())
                .param("failureClass", record.failureClass().name())
                .param("errorCode", record.errorCode())
                .param("errorMessage", record.errorMessage())
                .param("totalAttempts", record.totalAttempts())
                .param("replayCount", record.replayCount())
                .param("quarantinedAt", Timestamp.from(record.quarantinedAt()))
                .update();
    }

    public Optional<DeadLetterRecord> findById(UUID id) {
        return jdbcClient.sql("""
                SELECT id, job_id, workflow_id, tenant_id, job_type, queue_name, payload_json::text,
                       failure_class, error_code, error_message, total_attempts, replay_count,
                       quarantined_at, replayed_at, replayed_by
                FROM dead_letter_records
                WHERE id = :id
                """)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<DeadLetterRecord> findRecent(int limit) {
        return jdbcClient.sql("""
                SELECT id, job_id, workflow_id, tenant_id, job_type, queue_name, payload_json::text,
                       failure_class, error_code, error_message, total_attempts, replay_count,
                       quarantined_at, replayed_at, replayed_by
                FROM dead_letter_records
                ORDER BY quarantined_at DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(ROW_MAPPER)
                .list();
    }

    public void markReplayed(UUID id, String replayedBy, Instant replayedAt) {
        jdbcClient.sql("""
                UPDATE dead_letter_records
                SET replay_count = replay_count + 1,
                    replayed_at = :replayedAt,
                    replayed_by = :replayedBy
                WHERE id = :id
                """)
                .param("id", id)
                .param("replayedBy", replayedBy)
                .param("replayedAt", Timestamp.from(replayedAt))
                .update();
    }

    private static DeadLetterRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp replayed = rs.getTimestamp("replayed_at");
        return new DeadLetterRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("job_id", UUID.class),
                rs.getObject("workflow_id", UUID.class),
                rs.getString("tenant_id"),
                rs.getString("job_type"),
                rs.getString("queue_name"),
                rs.getString("payload_json"),
                FailureClass.valueOf(rs.getString("failure_class")),
                rs.getString("error_code"),
                rs.getString("error_message"),
                rs.getInt("total_attempts"),
                rs.getInt("replay_count"),
                rs.getTimestamp("quarantined_at").toInstant(),
                replayed == null ? null : replayed.toInstant(),
                rs.getString("replayed_by")
        );
    }
}
