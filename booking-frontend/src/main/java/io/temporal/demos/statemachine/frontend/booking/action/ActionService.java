package io.temporal.demos.statemachine.frontend.booking.action;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.demos.statemachine.api.BookingAction;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import org.springframework.stereotype.Service;

/**
 * Sends the actions of the detail page to a booking: the operator actions as Updates, the driver's ETA as a Signal.
 * The workflow decides whether an action is allowed: this class only relays its answer, when there is one.
 */
@Service
class ActionService {
    private final WorkflowClient client;

    ActionService(WorkflowClient client) {
        this.client = client;
    }

    /**
     * Sends the Update matching {@code action} and waits for its result. If no worker is running, the call waits
     * until one picks the Update up.
     */
    ActionResult update(String bookingId, BookingAction action, ActionRequest input) {
        var workflow = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(bookingId));
        try {
            var status = switch (action) {
                case ASSIGN_DRIVER -> workflow.driverAssigned(input.driverId());
                case PICK_UP -> workflow.pickUp();
                case DROP_OFF -> workflow.dropOff();
                case CANCEL -> workflow.cancel(input.reason());
            };
            return ActionResult.accepted(status);
        } catch (WorkflowUpdateException e) {
            // The workflow's validator rejected the Update: nothing was written to the history.
            return ActionResult.rejected(rejectionMessage(e));
        }
    }

    /**
     * Sends the {@code driverEta} Signal. The call returns once the Temporal server has recorded the Signal in the
     * history, even with no worker running. The workflow may then ignore it, and the sender never knows: a Signal has
     * no validator and no answer. The minutes are not checked here either, for the same reason. A closed or unknown
     * workflow raises {@link io.temporal.client.WorkflowNotFoundException}, which the JSON endpoints answer with 404.
     */
    void driverEta(String bookingId, int minutes) {
        var workflow = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(bookingId));
        workflow.driverEta(minutes);
    }

    /**
     * Extracts the validator's message from a rejected Update. The exception thrown by the validator reaches the
     * client as an {@link ApplicationFailure} somewhere in the cause chain; its original message is the text the
     * validator wrote, without the type prefix Temporal adds to {@code getMessage()}.
     */
    static String rejectionMessage(WorkflowUpdateException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ApplicationFailure failure) {
                return failure.getOriginalMessage();
            }
        }
        return exception.getMessage();
    }
}
