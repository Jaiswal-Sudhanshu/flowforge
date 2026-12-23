package io.flowforge.worker.handler;

import io.flowforge.domain.model.FailureClass;

/**
 * Structured outcome returned by a {@link JobHandler}.
 */
public sealed interface JobExecutionResult {
    record Success(String resultJson) implements JobExecutionResult {
    }

    record Failure(FailureClass failureClass, String errorCode, String errorMessage) implements JobExecutionResult {
    }
}
