package io.temporal.demos.statemachine.frontend.booking;

import static org.assertj.core.api.Assertions.assertThat;

import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import org.junit.jupiter.api.Test;

class UpdateRejectionsTest {
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();

    @Test
    void messageIsTheValidatorMessage() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot pick up: booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL.",
                "java.lang.IllegalStateException");
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", validatorFailure);

        assertThat(UpdateRejections.messageOf(exception))
                .isEqualTo("Cannot pick up: booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL.");
    }

    @Test
    void messageLooksDownTheCauseChain() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot assign a driver: driver ID is required", "java.lang.IllegalArgumentException");
        var wrapper = new RuntimeException("wrapper", validatorFailure);
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "driverAssigned", wrapper);

        assertThat(UpdateRejections.messageOf(exception))
                .isEqualTo("Cannot assign a driver: driver ID is required");
    }

    @Test
    void messageFallsBackToTheExceptionMessage() {
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", null);

        assertThat(UpdateRejections.messageOf(exception)).isEqualTo(exception.getMessage());
    }
}
