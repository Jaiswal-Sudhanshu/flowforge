package io.flowforge.controlplane.api;

import io.flowforge.domain.exception.FencingTokenMismatchException;
import io.flowforge.domain.exception.FlowForgeDomainException;
import io.flowforge.domain.exception.IllegalStateTransitionException;
import io.flowforge.domain.exception.InvalidWorkflowDagException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

/**
 * Maps domain and validation exceptions to RFC 7807 ProblemDetail payloads.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound(NoSuchElementException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        detail.setTitle("Resource Not Found");
        return detail;
    }

    @ExceptionHandler(FencingTokenMismatchException.class)
    public ProblemDetail handleFencingConflict(FencingTokenMismatchException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        detail.setTitle("Stale Fencing Token");
        detail.setProperty("errorCode", ex.errorCode());
        return detail;
    }

    @ExceptionHandler(IllegalStateTransitionException.class)
    public ProblemDetail handleIllegalTransition(IllegalStateTransitionException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        detail.setTitle("Illegal State Transition");
        detail.setProperty("errorCode", ex.errorCode());
        return detail;
    }

    @ExceptionHandler(InvalidWorkflowDagException.class)
    public ProblemDetail handleInvalidDag(InvalidWorkflowDagException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        detail.setTitle("Invalid Workflow DAG");
        detail.setProperty("errorCode", ex.errorCode());
        return detail;
    }

    @ExceptionHandler(FlowForgeDomainException.class)
    public ProblemDetail handleDomain(FlowForgeDomainException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        detail.setTitle("Domain Invariant Violation");
        detail.setProperty("errorCode", ex.errorCode());
        return detail;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .findFirst()
                .orElse("Request validation failed");
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, message);
        detail.setTitle("Validation Error");
        return detail;
    }
}
