package io.temporal.demos.statemachine.frontend.booking;

import io.grpc.StatusRuntimeException;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowServiceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns Temporal client errors raised by the JSON endpoints, called by the Alpine.js components of the pages, into
 * problem details.
 *
 * <p>Scoped to {@code @RestController} so the HTML pages keep Spring's default error page.
 */
@RestControllerAdvice(annotations = RestController.class)
class TemporalErrorHandler {
    /** Unknown workflow ID, or an Update or a Signal sent to a workflow that has already closed. */
    @ExceptionHandler(WorkflowNotFoundException.class)
    ProblemDetail workflowNotFound(WorkflowNotFoundException exception) {
        var workflowId = exception.getExecution().getWorkflowId();
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Workflow " + workflowId + " not found, or already closed");
        problem.setTitle("Workflow not found");
        return problem;
    }

    /** The Temporal server is unreachable or refused the call. */
    @ExceptionHandler({WorkflowServiceException.class, StatusRuntimeException.class})
    ProblemDetail temporalUnavailable(RuntimeException exception) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
        problem.setTitle("Temporal service unavailable");
        return problem;
    }
}
