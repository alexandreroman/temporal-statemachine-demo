package io.temporal.demos.statemachine.frontend.booking;

import io.grpc.Status;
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

    /**
     * A call to the Temporal server failed: 503 when the server could not be reached in time, 502 when it answered
     * with an error, e.g. {@code INVALID_ARGUMENT} for a search attribute the namespace does not declare, or
     * {@code PERMISSION_DENIED}. Only the first one is worth retrying as is.
     */
    @ExceptionHandler({WorkflowServiceException.class, StatusRuntimeException.class})
    ProblemDetail temporalCallFailed(RuntimeException exception) {
        var grpcError = grpcErrorOf(exception);
        // The SDK's own message only names the workflow; the gRPC status says what went wrong.
        var detail = grpcError == null ? exception.getMessage() : grpcError.getMessage();

        if (grpcError != null && isUnreachable(grpcError.getStatus().getCode())) {
            var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail);
            problem.setTitle("Temporal service unavailable");
            return problem;
        }
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, detail);
        problem.setTitle("Temporal call failed");
        return problem;
    }

    /** The gRPC error in the cause chain: the SDK wraps it in its own exceptions. */
    private static StatusRuntimeException grpcErrorOf(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpcError) {
                return grpcError;
            }
        }
        return null;
    }

    private static boolean isUnreachable(Status.Code code) {
        return code == Status.Code.UNAVAILABLE || code == Status.Code.DEADLINE_EXCEEDED;
    }
}
