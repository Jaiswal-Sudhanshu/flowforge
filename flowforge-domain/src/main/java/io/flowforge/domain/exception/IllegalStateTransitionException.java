package io.flowforge.domain.exception;

/**
 * Raised whenever code attempts an illegal transition on a domain state machine.
 */
public class IllegalStateTransitionException extends FlowForgeDomainException {
    public IllegalStateTransitionException(String entityType, String fromState, String toState) {
        super(
                "ILLEGAL_STATE_TRANSITION",
                "Illegal %s state transition: %s -> %s".formatted(entityType, fromState, toState)
        );
    }
}
