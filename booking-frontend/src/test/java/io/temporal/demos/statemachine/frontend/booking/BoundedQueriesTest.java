package io.temporal.demos.statemachine.frontend.booking;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.Status;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowQueryException;
import io.temporal.client.WorkflowServiceException;
import org.junit.jupiter.api.Test;

class BoundedQueriesTest {
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();

    @Test
    void anExpiredDeadlineMeansNoWorker() {
        var exception = serviceException(Status.DEADLINE_EXCEEDED);

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isTrue();
        assertThat(BoundedQueries.failureMessage(exception)).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
    }

    // Once the server has noticed that nobody polls the task queue, it refuses the Query at once.
    @Test
    void noPollerSeenMeansNoWorker() {
        var exception = serviceException(Status.FAILED_PRECONDITION.withDescription(
                "No poller seen for task queue recently, worker may be down."));

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isTrue();
        assertThat(BoundedQueries.failureMessage(exception)).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
    }

    // Same gRPC code, but a worker is there: it fails the workflow task, after a non-determinism error for instance.
    @Test
    void aFailingWorkflowTaskIsNotAMissingWorker() {
        var exception = serviceException(Status.FAILED_PRECONDITION.withDescription(
                "Cannot query workflow due to Workflow Task in failed state."));

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isFalse();
        assertThat(BoundedQueries.failureMessage(exception))
                .isEqualTo("Query failed: Cannot query workflow due to Workflow Task in failed state.");
    }

    @Test
    void aServerRefusalWithoutDescriptionNamesItsCode() {
        var exception = serviceException(Status.PERMISSION_DENIED);

        assertThat(BoundedQueries.failureMessage(exception)).isEqualTo("Query failed: PERMISSION_DENIED");
    }

    @Test
    void aFailingQueryHandlerIsNotAMissingWorker() {
        var exception = new WorkflowQueryException(
                EXECUTION, "BookingWorkflow", new IllegalStateException("handler failed"));

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isFalse();
        assertThat(BoundedQueries.failureMessage(exception)).startsWith("Query failed: ");
    }

    private static WorkflowServiceException serviceException(Status status) {
        return new WorkflowServiceException(EXECUTION, "BookingWorkflow", status.asRuntimeException());
    }
}
