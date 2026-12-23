package io.flowforge.persistence;

import io.flowforge.domain.model.StateTransition;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

/**
 * Append-only audit repository for all entity state transitions.
 */
@Repository
public class StateTransitionRepository {
    private static final RowMapper<StateTransition> ROW_MAPPER = StateTransitionRepository::mapRow;

    private final JdbcClient jdbcClient;

    public StateTransitionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void append(StateTransition transition) {
        jdbcClient.sql("""
                INSERT INTO state_transitions (
                    id, entity_type, entity_id, from_state, to_state,
                    reason, actor, correlation_id, occurred_at
                ) VALUES (
                    :id, :entityType, :entityId, :fromState, :toState,
                    :reason, :actor, :correlationId, :occurredAt
                )
                """)
                .param("id", transition.id())
                .param("entityType", transition.entityType())
                .param("entityId", transition.entityId())
                .param("fromState", transition.fromState())
                .param("toState", transition.toState())
                .param("reason", transition.reason())
                .param("actor", transition.actor())
                .param("correlationId", transition.correlationId())
                .param("occurredAt", Timestamp.from(transition.occurredAt()))
                .update();
    }

    public List<StateTransition> findByEntity(String entityType, String entityId) {
        return jdbcClient.sql("""
                SELECT id, entity_type, entity_id, from_state, to_state,
                       reason, actor, correlation_id, occurred_at
                FROM state_transitions
                WHERE entity_type = :entityType AND entity_id = :entityId
                ORDER BY occurred_at ASC
                """)
                .param("entityType", entityType)
                .param("entityId", entityId)
                .query(ROW_MAPPER)
                .list();
    }

    public List<StateTransition> findRecent(int limit) {
        return jdbcClient.sql("""
                SELECT id, entity_type, entity_id, from_state, to_state,
                       reason, actor, correlation_id, occurred_at
                FROM state_transitions
                ORDER BY occurred_at DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(ROW_MAPPER)
                .list();
    }

    private static StateTransition mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StateTransition(
                rs.getObject("id", UUID.class),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("from_state"),
                rs.getString("to_state"),
                rs.getString("reason"),
                rs.getString("actor"),
                rs.getString("correlation_id"),
                rs.getTimestamp("occurred_at").toInstant()
        );
    }
}
