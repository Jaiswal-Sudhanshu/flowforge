package io.flowforge.persistence;

import io.flowforge.domain.model.Workflow;
import io.flowforge.domain.model.WorkflowStatus;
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
 * PostgreSQL repository for {@link Workflow} aggregates.
 */
@Repository
public class WorkflowRepository {
    private static final RowMapper<Workflow> ROW_MAPPER = WorkflowRepository::mapRow;

    private final JdbcClient jdbcClient;

    public WorkflowRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void insert(Workflow workflow) {
        jdbcClient.sql("""
                INSERT INTO workflows (
                    id, tenant_id, name, version, idempotency_key,
                    status, correlation_id, created_at, updated_at
                ) VALUES (
                    :id, :tenantId, :name, :version, :idempotencyKey,
                    :status, :correlationId, :createdAt, :updatedAt
                )
                """)
                .param("id", workflow.id())
                .param("tenantId", workflow.tenantId())
                .param("name", workflow.name())
                .param("version", workflow.version())
                .param("idempotencyKey", workflow.idempotencyKey())
                .param("status", workflow.status().name())
                .param("correlationId", workflow.correlationId())
                .param("createdAt", Timestamp.from(workflow.createdAt()))
                .param("updatedAt", Timestamp.from(workflow.updatedAt()))
                .update();
    }

    public Optional<Workflow> findById(UUID id) {
        return jdbcClient.sql("""
                SELECT id, tenant_id, name, version, idempotency_key, status, correlation_id, created_at, updated_at
                FROM workflows
                WHERE id = :id
                """)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public Optional<Workflow> findByTenantAndIdempotencyKey(String tenantId, String idempotencyKey) {
        return jdbcClient.sql("""
                SELECT id, tenant_id, name, version, idempotency_key, status, correlation_id, created_at, updated_at
                FROM workflows
                WHERE tenant_id = :tenantId AND idempotency_key = :idempotencyKey
                """)
                .param("tenantId", tenantId)
                .param("idempotencyKey", idempotencyKey)
                .query(ROW_MAPPER)
                .optional();
    }

    public List<Workflow> findRecent(int limit, String tenantId) {
        if (tenantId != null && !tenantId.isBlank()) {
            return jdbcClient.sql("""
                    SELECT id, tenant_id, name, version, idempotency_key, status, correlation_id, created_at, updated_at
                    FROM workflows
                    WHERE tenant_id = :tenantId
                    ORDER BY created_at DESC
                    LIMIT :limit
                    """)
                    .param("tenantId", tenantId)
                    .param("limit", limit)
                    .query(ROW_MAPPER)
                    .list();
        }
        return jdbcClient.sql("""
                SELECT id, tenant_id, name, version, idempotency_key, status, correlation_id, created_at, updated_at
                FROM workflows
                ORDER BY created_at DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(ROW_MAPPER)
                .list();
    }

    public void updateStatus(UUID id, WorkflowStatus status, Instant updatedAt) {
        jdbcClient.sql("""
                UPDATE workflows
                SET status = :status, updated_at = :updatedAt
                WHERE id = :id
                """)
                .param("id", id)
                .param("status", status.name())
                .param("updatedAt", Timestamp.from(updatedAt))
                .update();
    }

    private static Workflow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Workflow(
                rs.getObject("id", UUID.class),
                rs.getString("tenant_id"),
                rs.getString("name"),
                rs.getInt("version"),
                rs.getString("idempotency_key"),
                WorkflowStatus.valueOf(rs.getString("status")),
                rs.getString("correlation_id"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }
}
