package io.flowforge.domain.model;

/**
 * Classification driving retry vs immediate dead-lettering decisions.
 */
public enum FailureClass {
    TRANSIENT,
    TERMINAL
}
