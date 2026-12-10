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
        var exception = new WorkflowServiceException(
                EXECUTION, "BookingWorkflow", Status.DEADLINE_EXCEEDED.asRuntimeException());

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isTrue();
        assertThat(BoundedQueries.failureMessage(exception)).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
    }

    @Test
    void aFailingQueryHandlerIsNotAMissingWorker() {
        var exception = new WorkflowQueryException(
                EXECUTION, "BookingWorkflow", new IllegalStateException("handler failed"));

        assertThat(BoundedQueries.isWorkerUnavailable(exception)).isFalse();
        assertThat(BoundedQueries.failureMessage(exception)).startsWith("Query failed: ");
    }
}
