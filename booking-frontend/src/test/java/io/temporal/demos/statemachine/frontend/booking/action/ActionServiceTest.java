package io.temporal.demos.statemachine.frontend.booking.action;

import static io.temporal.demos.statemachine.api.BookingAction.ASSIGN_DRIVER;
import static io.temporal.demos.statemachine.api.BookingAction.CANCEL;
import static io.temporal.demos.statemachine.api.BookingAction.DROP_OFF;
import static io.temporal.demos.statemachine.api.BookingAction.PICK_UP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.failure.ApplicationFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ActionServiceTest {
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();
    private static final String REJECTION = "Cannot pick up: booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL.";

    private final WorkflowClient client = mock(WorkflowClient.class);
    private final BookingWorkflow workflow = mock(BookingWorkflow.class);
    private final ActionService service = new ActionService(client);

    @BeforeEach
    void setUp() {
        when(client.newWorkflowStub(BookingWorkflow.class, "booking-8f3a2c")).thenReturn(workflow);
    }

    @Test
    void assignDriverSendsTheDriverAssignedUpdate() {
        when(workflow.driverAssigned("driver-42")).thenReturn(BookingStatus.DRIVER_ASSIGNED);

        var result = service.update("8f3a2c", ASSIGN_DRIVER, new ActionRequest("driver-42", null));

        assertThat(result).isEqualTo(ActionResult.accepted(BookingStatus.DRIVER_ASSIGNED));
    }

    @Test
    void pickUpSendsThePickUpUpdate() {
        when(workflow.pickUp()).thenReturn(BookingStatus.PICKED_UP);

        var result = service.update("8f3a2c", PICK_UP, ActionRequest.EMPTY);

        assertThat(result).isEqualTo(ActionResult.accepted(BookingStatus.PICKED_UP));
    }

    @Test
    void dropOffSendsTheDropOffUpdate() {
        when(workflow.dropOff()).thenReturn(BookingStatus.COMPLETED);

        var result = service.update("8f3a2c", DROP_OFF, ActionRequest.EMPTY);

        assertThat(result).isEqualTo(ActionResult.accepted(BookingStatus.COMPLETED));
    }

    @Test
    void cancelSendsTheCancelUpdateWithItsReason() {
        when(workflow.cancel("Customer changed plans")).thenReturn(BookingStatus.CANCELLED);

        var result = service.update("8f3a2c", CANCEL, new ActionRequest(null, "Customer changed plans"));

        assertThat(result).isEqualTo(ActionResult.accepted(BookingStatus.CANCELLED));
        assertThat(result.message()).isEqualTo("Booking is now CANCELLED");
    }

    // The validator refused the Update before anything was written to the history: its message is relayed as is.
    @Test
    void rejectedUpdateRelaysTheValidatorMessage() {
        var validatorFailure = ApplicationFailure.newFailure(REJECTION, "java.lang.IllegalStateException");
        when(workflow.pickUp())
                .thenThrow(new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", validatorFailure));

        var result = service.update("8f3a2c", PICK_UP, ActionRequest.EMPTY);

        assertThat(result.ok()).isFalse();
        assertThat(result.message()).isEqualTo(REJECTION);
        assertThat(result.status()).isNull();
    }

    @Test
    void driverEtaSignalsTheBookingWorkflow() {
        service.driverEta("8f3a2c", 5);

        verify(workflow).driverEta(5);
    }
}
