package io.flowforge.worker.handler;

/**
 * Strategy contract for executing a specific {@code jobType}.
 */
public interface JobHandler {
    String jobType();

    JobExecutionResult execute(String jobId, String payloadJson);
}
