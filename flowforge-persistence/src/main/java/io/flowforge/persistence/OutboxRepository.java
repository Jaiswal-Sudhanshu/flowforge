package io.flowforge.persistence;

import io.flowforge.domain.model.OutboxStatus;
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
 * Transactional outbox store supporting multi-instance relay polling via FOR UPDATE SKIP LOCKED.
 */
@Repository
public class OutboxRepository {
    private static final RowMapper<OutboxRecord> ROW_MAPPER = OutboxRepository::mapRow;

    private final JdbcClient jdbcClient;

    public OutboxRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(OutboxRecord record) {
        jdbcClient.sql("""
                INSERT INTO outbox_events (
                    id, topic, partition_key, event_type, schema_version,
                    aggregate_type, aggregate_id, correlation_id, fencing_token,
                    payload_json, status, retry_count, created_at
                ) VALUES (
                    :id, :topic, :partitionKey, :eventType, :schemaVersion,
                    :aggregateType, :aggregateId, :correlationId, :fencingToken,
                    CAST(:payloadJson AS jsonb), :status, :retryCount, :createdAt
                )
                """)
                .param("id", record.id())
                .param("topic", record.topic())
                .param("partitionKey", record.partitionKey())
                .param("eventType", record.eventType())
                .param("schemaVersion", record.schemaVersion())
                .param("aggregateType", record.aggregateType())
                .param("aggregateId", record.aggregateId())
                .param("correlationId", record.correlationId())
                .param("fencingToken", record.fencingToken())
                .param("payloadJson", record.payloadJson())
                .param("status", record.status().name())
                .param("retryCount", record.retryCount())
                .param("createdAt", Timestamp.from(record.createdAt()))
                .update();
    }

    public List<OutboxRecord> lockNextPendingBatch(int batchSize) {
        return jdbcClient.sql("""
                SELECT id, topic, partition_key, event_type, schema_version,
                       aggregate_type, aggregate_id, correlation_id, fencing_token,
                       payload_json::text, status, retry_count, last_error, created_at, published_at
                FROM outbox_events
                WHERE status = 'PENDING'
                ORDER BY created_at ASC
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
                """)
                .param("batchSize", batchSize)
                .query(ROW_MAPPER)
                .list();
    }

    public void markPublished(UUID id, Instant publishedAt) {
        jdbcClient.sql("""
                UPDATE outbox_events
                SET status = 'PUBLISHED', published_at = :publishedAt, last_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("publishedAt", Timestamp.from(publishedAt))
                .update();
    }

    public void markFailure(UUID id, String error, int maxRetries) {
        jdbcClient.sql("""
                UPDATE outbox_events
                SET retry_count = retry_count + 1,
                    last_error = :error,
                    status = CASE WHEN retry_count + 1 >= :maxRetries THEN 'FAILED' ELSE 'PENDING' END
                WHERE id = :id
                """)
                .param("id", id)
                .param("error", error)
                .param("maxRetries", maxRetries)
                .update();
    }

    public long countByStatus(OutboxStatus status) {
        return jdbcClient.sql("SELECT COUNT(*) FROM outbox_events WHERE status = :status")
                .param("status", status.name())
                .query(Long.class)
                .single();
    }

    private static OutboxRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp published = rs.getTimestamp("published_at");
        long tokenVal = rs.getLong("fencing_token");
        Long fencingToken = rs.wasNull() ? null : tokenVal;
        return new OutboxRecord(
                rs.getObject("id", UUID.class),
                rs.getString("topic"),
                rs.getString("partition_key"),
                rs.getString("event_type"),
                rs.getInt("schema_version"),
                rs.getString("aggregate_type"),
                rs.getString("aggregate_id"),
                rs.getString("correlation_id"),
                fencingToken,
                rs.getString("payload_json"),
                OutboxStatus.valueOf(rs.getString("status")),
                rs.getInt("retry_count"),
                rs.getString("last_error"),
                rs.getTimestamp("created_at").toInstant(),
                published == null ? null : published.toInstant()
        );
    }
}
