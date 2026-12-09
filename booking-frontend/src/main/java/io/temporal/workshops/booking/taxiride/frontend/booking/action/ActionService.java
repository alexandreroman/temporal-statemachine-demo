package io.temporal.workshops.booking.taxiride.frontend.booking.action;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import org.springframework.stereotype.Service;

/**
 * Sends the actions of the detail page to a booking as Updates. The workflow decides whether an action is allowed:
 * this class only relays its answer.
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
