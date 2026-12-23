package io.flowforge.controlplane.api;

import io.flowforge.domain.exception.FencingTokenMismatchException;
import io.flowforge.domain.exception.InvalidWorkflowDagException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsFencingMismatchToConflict() {
        ProblemDetail detail = handler.handleFencingConflict(new FencingTokenMismatchException("job-99", 2L));
        assertThat(detail.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(detail.getProperties()).containsEntry("errorCode", "FENCING_TOKEN_MISMATCH");
    }

    @Test
    void mapsInvalidDagToBadRequestAndNotFoundTo404() {
        ProblemDetail dag = handler.handleInvalidDag(new InvalidWorkflowDagException("cycle detected"));
        assertThat(dag.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());

        ProblemDetail missing = handler.handleNotFound(new NoSuchElementException("not found"));
        assertThat(missing.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }
}
