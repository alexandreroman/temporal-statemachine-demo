package io.temporal.demos.statemachine.frontend.booking.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.failure.ApplicationFailure;
import org.junit.jupiter.api.Test;

class ActionServiceTest {
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();

    @Test
    void driverEtaSignalsTheBookingWorkflow() {
        var client = mock(WorkflowClient.class);
        var workflow = mock(BookingWorkflow.class);
        when(client.newWorkflowStub(BookingWorkflow.class, "booking-8f3a2c")).thenReturn(workflow);

        new ActionService(client).driverEta("8f3a2c", 5);

        verify(workflow).driverEta(5);
    }

    @Test
    void rejectionMessageIsTheValidatorMessage() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot pick up: booking is CONFIRMED, expected DRIVER_ASSIGNED", "java.lang.IllegalStateException");
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", validatorFailure);

        assertThat(ActionService.rejectionMessage(exception))
                .isEqualTo("Cannot pick up: booking is CONFIRMED, expected DRIVER_ASSIGNED");
    }

    @Test
    void rejectionMessageLooksDownTheCauseChain() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot assign a driver: driver ID is required", "java.lang.IllegalArgumentException");
        var wrapper = new RuntimeException("wrapper", validatorFailure);
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "driverAssigned", wrapper);

        assertThat(ActionService.rejectionMessage(exception))
                .isEqualTo("Cannot assign a driver: driver ID is required");
    }

    @Test
    void rejectionMessageFallsBackToTheExceptionMessage() {
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", null);

        assertThat(ActionService.rejectionMessage(exception)).isEqualTo(exception.getMessage());
    }
}
