package io.flowforge.persistence;

import io.flowforge.domain.model.PriorityTier;
import io.flowforge.domain.model.QueuePolicy;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL repository for queue concurrency and default priority policies.
 */
@Repository
public class QueuePolicyRepository {
    private static final RowMapper<QueuePolicy> ROW_MAPPER = QueuePolicyRepository::mapRow;

    private final JdbcClient jdbcClient;

    public QueuePolicyRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<QueuePolicy> findAll() {
        return jdbcClient.sql("""
                SELECT queue_name, max_global_concurrency, max_per_tenant_concurrency, default_priority
                FROM queue_policies
                ORDER BY queue_name ASC
                """)
                .query(ROW_MAPPER)
                .list();
    }

    public Optional<QueuePolicy> findByName(String queueName) {
        return jdbcClient.sql("""
                SELECT queue_name, max_global_concurrency, max_per_tenant_concurrency, default_priority
                FROM queue_policies
                WHERE queue_name = :queueName
                """)
                .param("queueName", queueName)
                .query(ROW_MAPPER)
                .optional();
    }

    public void upsert(QueuePolicy policy) {
        jdbcClient.sql("""
                INSERT INTO queue_policies (queue_name, max_global_concurrency, max_per_tenant_concurrency, default_priority, updated_at)
                VALUES (:queueName, :maxGlobal, :maxPerTenant, :defaultPriority, NOW())
                ON CONFLICT (queue_name) DO UPDATE SET
                    max_global_concurrency = EXCLUDED.max_global_concurrency,
                    max_per_tenant_concurrency = EXCLUDED.max_per_tenant_concurrency,
                    default_priority = EXCLUDED.default_priority,
                    updated_at = NOW()
                """)
                .param("queueName", policy.queueName())
                .param("maxGlobal", policy.maxGlobalConcurrency())
                .param("maxPerTenant", policy.maxPerTenantConcurrency())
                .param("defaultPriority", policy.defaultPriority().name())
                .update();
    }

    private static QueuePolicy mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new QueuePolicy(
                rs.getString("queue_name"),
                rs.getInt("max_global_concurrency"),
                rs.getInt("max_per_tenant_concurrency"),
                PriorityTier.valueOf(rs.getString("default_priority"))
        );
    }
}
