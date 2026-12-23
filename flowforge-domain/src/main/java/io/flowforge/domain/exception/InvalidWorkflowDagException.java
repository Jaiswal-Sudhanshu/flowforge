package io.flowforge.domain.exception;

/**
 * Raised when a submitted workflow DAG contains cycles, unknown dependencies, or duplicate keys.
 */
public class InvalidWorkflowDagException extends FlowForgeDomainException {
    public InvalidWorkflowDagException(String message) {
        super("INVALID_WORKFLOW_DAG", message);
    }
}
