package io.flowforge.worker.handler;

import io.flowforge.domain.model.FailureClass;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JobHandlerRegistryTest {

    private final JobHandlerRegistry registry = new JobHandlerRegistry();

    @Test
    void computesRealSha256Digest() {
        JobHandler handler = registry.resolve("compute.digest");
        JobExecutionResult result = handler.execute("job-1", "{\"hello\":\"world\"}");
        assertThat(result).isInstanceOf(JobExecutionResult.Success.class);
        assertThat(((JobExecutionResult.Success) result).resultJson()).contains("sha256");
    }

    @Test
    void classifiesFlakyAndPoisonPillHandlersCorrectly() {
        JobExecutionResult flaky = registry.resolve("chaos.flaky").execute("job-2", "{\"alwaysFail\":true}");
        assertThat(flaky).isInstanceOf(JobExecutionResult.Failure.class);
        assertThat(((JobExecutionResult.Failure) flaky).failureClass()).isEqualTo(FailureClass.TRANSIENT);

        JobExecutionResult poison = registry.resolve("chaos.poison").execute("job-3", "{}");
        assertThat(poison).isInstanceOf(JobExecutionResult.Failure.class);
        assertThat(((JobExecutionResult.Failure) poison).failureClass()).isEqualTo(FailureClass.TERMINAL);
    }
}
