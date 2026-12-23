package io.flowforge.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.flowforge.domain.model.WorkerNode;
import io.flowforge.domain.model.WorkerStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL repository for registered {@link WorkerNode} cluster members.
 */
@Repository
public class WorkerNodeRepository {
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final RowMapper<WorkerNode> rowMapper;

    public WorkerNodeRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
        this.rowMapper = this::mapRow;
    }

    public void upsert(WorkerNode node) {
        jdbcClient.sql("""
                INSERT INTO worker_nodes (
                    worker_id, hostname, port, supported_job_types, queue_affinities,
                    max_concurrency, active_concurrency, status, registered_at, last_heartbeat_at, updated_at
                ) VALUES (
                    :workerId, :hostname, :port, CAST(:supportedJobTypes AS jsonb), CAST(:queueAffinities AS jsonb),
                    :maxConcurrency, :activeConcurrency, :status, :registeredAt, :lastHeartbeatAt, :updatedAt
                )
                ON CONFLICT (worker_id) DO UPDATE SET
                    hostname = EXCLUDED.hostname,
                    port = EXCLUDED.port,
                    supported_job_types = EXCLUDED.supported_job_types,
                    queue_affinities = EXCLUDED.queue_affinities,
                    max_concurrency = EXCLUDED.max_concurrency,
                    active_concurrency = EXCLUDED.active_concurrency,
                    status = EXCLUDED.status,
                    last_heartbeat_at = EXCLUDED.last_heartbeat_at,
                    updated_at = EXCLUDED.updated_at
                """)
                .param("workerId", node.workerId())
                .param("hostname", node.hostname())
                .param("port", node.port())
                .param("supportedJobTypes", writeJson(node.supportedJobTypes()))
                .param("queueAffinities", writeJson(node.queueAffinities()))
                .param("maxConcurrency", node.maxConcurrency())
                .param("activeConcurrency", node.activeConcurrency())
                .param("status", node.status().name())
                .param("registeredAt", Timestamp.from(node.registeredAt()))
                .param("lastHeartbeatAt", Timestamp.from(node.lastHeartbeatAt()))
                .param("updatedAt", Timestamp.from(node.updatedAt()))
                .update();
    }

    public int recordHeartbeat(String workerId, int activeConcurrency, WorkerStatus status, Instant now) {
        return jdbcClient.sql("""
                UPDATE worker_nodes
                SET active_concurrency = :activeConcurrency,
                    status = :status,
                    last_heartbeat_at = :now,
                    updated_at = :now
                WHERE worker_id = :workerId
                """)
                .param("workerId", workerId)
                .param("activeConcurrency", activeConcurrency)
                .param("status", status.name())
                .param("now", Timestamp.from(now))
                .update();
    }

    public void updateStatus(String workerId, WorkerStatus status, Instant now) {
        jdbcClient.sql("""
                UPDATE worker_nodes
                SET status = :status,
                    updated_at = :now
                WHERE worker_id = :workerId
                """)
                .param("workerId", workerId)
                .param("status", status.name())
                .param("now", Timestamp.from(now))
                .update();
    }

    public Optional<WorkerNode> findById(String workerId) {
        return jdbcClient.sql("""
                SELECT worker_id, hostname, port, supported_job_types::text, queue_affinities::text,
                       max_concurrency, active_concurrency, status, registered_at, last_heartbeat_at, updated_at
                FROM worker_nodes
                WHERE worker_id = :workerId
                """)
                .param("workerId", workerId)
                .query(rowMapper)
                .optional();
    }

    public List<WorkerNode> findAll() {
        return jdbcClient.sql("""
                SELECT worker_id, hostname, port, supported_job_types::text, queue_affinities::text,
                       max_concurrency, active_concurrency, status, registered_at, last_heartbeat_at, updated_at
                FROM worker_nodes
                ORDER BY status ASC, worker_id ASC
                """)
                .query(rowMapper)
                .list();
    }

    public List<WorkerNode> findStaleHealthy(Instant suspectBefore) {
        return jdbcClient.sql("""
                SELECT worker_id, hostname, port, supported_job_types::text, queue_affinities::text,
                       max_concurrency, active_concurrency, status, registered_at, last_heartbeat_at, updated_at
                FROM worker_nodes
                WHERE status = 'HEALTHY' AND last_heartbeat_at < :suspectBefore
                """)
                .param("suspectBefore", Timestamp.from(suspectBefore))
                .query(rowMapper)
                .list();
    }

    public List<WorkerNode> findDeadCandidates(Instant deadBefore) {
        return jdbcClient.sql("""
                SELECT worker_id, hostname, port, supported_job_types::text, queue_affinities::text,
                       max_concurrency, active_concurrency, status, registered_at, last_heartbeat_at, updated_at
                FROM worker_nodes
                WHERE status IN ('HEALTHY', 'SUSPECT', 'DRAINING') AND last_heartbeat_at < :deadBefore
                """)
                .param("deadBefore", Timestamp.from(deadBefore))
                .query(rowMapper)
                .list();
    }

    private String writeJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize worker capabilities", e);
        }
    }

    private List<String> readJson(String raw) {
        try {
            return objectMapper.readValue(raw == null ? "[]" : raw, STRING_LIST);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private WorkerNode mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WorkerNode(
                rs.getString("worker_id"),
                rs.getString("hostname"),
                rs.getInt("port"),
                readJson(rs.getString("supported_job_types")),
                readJson(rs.getString("queue_affinities")),
                rs.getInt("max_concurrency"),
                rs.getInt("active_concurrency"),
                WorkerStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("registered_at").toInstant(),
                rs.getTimestamp("last_heartbeat_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
