package io.flowforge.domain.policy;

import io.flowforge.domain.exception.InvalidWorkflowDagException;
import io.flowforge.domain.model.JobSpec;
import io.flowforge.domain.model.PriorityTier;
import io.flowforge.domain.model.RetryPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowDagValidatorTest {

    private static JobSpec spec(String key, List<String> deps) {
        return new JobSpec(key, "http.call", "default", PriorityTier.NORMAL, "{}", deps, RetryPolicy.standard(), 30_000L, null);
    }

    @Test
    void sortsValidDiamondDagTopologically() {
        List<JobSpec> sorted = WorkflowDagValidator.validateAndSort(List.of(
                spec("aggregate", List.of("enrich-a", "enrich-b")),
                spec("enrich-a", List.of("ingest")),
                spec("enrich-b", List.of("ingest")),
                spec("ingest", List.of())
        ));

        List<String> keys = sorted.stream().map(JobSpec::key).toList();
        assertThat(keys.indexOf("ingest")).isLessThan(keys.indexOf("enrich-a"));
        assertThat(keys.indexOf("ingest")).isLessThan(keys.indexOf("enrich-b"));
        assertThat(keys.indexOf("enrich-a")).isLessThan(keys.indexOf("aggregate"));
        assertThat(keys.indexOf("enrich-b")).isLessThan(keys.indexOf("aggregate"));
    }

    @Test
    void rejectsCyclesUnknownDependenciesSelfEdgesAndDuplicates() {
        assertThatThrownBy(() -> WorkflowDagValidator.validateAndSort(List.of(
                spec("a", List.of("b")),
                spec("b", List.of("a"))
        ))).isInstanceOf(InvalidWorkflowDagException.class).hasMessageContaining("cycle");

        assertThatThrownBy(() -> WorkflowDagValidator.validateAndSort(List.of(
                spec("a", List.of("missing"))
        ))).isInstanceOf(InvalidWorkflowDagException.class).hasMessageContaining("unknown dependency");

        assertThatThrownBy(() -> WorkflowDagValidator.validateAndSort(List.of(
                spec("a", List.of("a"))
        ))).isInstanceOf(InvalidWorkflowDagException.class).hasMessageContaining("itself");

        assertThatThrownBy(() -> WorkflowDagValidator.validateAndSort(List.of(
                spec("a", List.of()),
                spec("a", List.of())
        ))).isInstanceOf(InvalidWorkflowDagException.class).hasMessageContaining("Duplicate");
    }
}
