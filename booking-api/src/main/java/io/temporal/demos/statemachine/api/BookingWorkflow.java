package io.temporal.demos.statemachine.api;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.UpdateMethod;
import io.temporal.workflow.UpdateValidatorMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Durable booking of a taxi ride: one workflow execution per booking, from request to completion or cancellation.
 *
 * <p><b>Updates for commands, a Signal for facts.</b> Operator actions that change the status are Updates with
 * validators: the caller waits and gets the new status back, or the refusal. Each validator runs before anything is
 * written to the history; when the transition is not allowed, it throws, the caller receives the message, and the
 * history stays untouched. The {@link #driverEta(int)} Signal is different: it is a fact the driver app notifies,
 * fire-and-forget. It has no validator and no answer, so the sender never learns whether the workflow applied it,
 * and it is recorded in the history ({@code WorkflowExecutionSignaled}) even when the workflow ignores it.
 *
 * <p><b>Query vs visibility.</b> The {@link #view()} Query reads the live state of one running workflow; it needs a
 * worker to answer. Listing and filtering many bookings goes through visibility instead, using the
 * {@link Bookings#BOOKING_STATUS} search attribute: it is served by the Temporal server alone, but it is eventually
 * consistent.
 *
 * <p><b>A child workflow for the feedback.</b> Once the ride is completed, the booking starts a
 * {@link FeedbackWorkflow} child with the {@code ABANDON} parent close policy, waits for the child to start (not for
 * its result), and completes. The child collects the customer's rating on its own, after the booking has closed; the
 * view names it in {@link BookingView#feedbackWorkflowId()}.
 *
 * <p><b>Handler descriptions.</b> Each handler {@code description} is returned in the workflow definition by the
 * built-in {@code __temporal_workflow_metadata} Query, which a running worker answers and which the Temporal UI and
 * {@code temporal workflow metadata} read. An Update or a Signal has no per-call summary, unlike an activity: the
 * history records its name and arguments, and the description explains what it is for.
 */
@WorkflowInterface
public interface BookingWorkflow {
    /** Runs the whole booking and returns its final status, {@code COMPLETED} or {@code CANCELLED}. */
    @WorkflowMethod
    BookingStatus book(BookingRequest request);

    /** Current state of the booking; read-only, never recorded in the history. */
    @QueryMethod(description = "Current state of the booking, its timeline and the actions allowed now")
    BookingView view();

    @UpdateMethod(description = "Assign a driver to a confirmed booking")
    BookingStatus driverAssigned(String driverId);

    @UpdateValidatorMethod(updateName = "driverAssigned")
    void validateDriverAssigned(String driverId);

    @UpdateMethod(description = "Mark the customer as picked up by the driver")
    BookingStatus pickUp();

    @UpdateValidatorMethod(updateName = "pickUp")
    void validatePickUp();

    @UpdateMethod(description = "Mark the ride as completed at the drop-off")
    BookingStatus dropOff();

    @UpdateValidatorMethod(updateName = "dropOff")
    void validateDropOff();

    /** Asks the workflow to run the compensations and returns {@code CANCELLED} only once they are all done. */
    @UpdateMethod(description = "Cancel the booking before pick-up and undo the steps already done")
    BookingStatus cancel(String reason);

    @UpdateValidatorMethod(updateName = "cancel")
    void validateCancel(String reason);

    /**
     * The driver app reports how many minutes away the driver is, repeatedly; the last value wins. A Signal returns
     * as soon as the Temporal server has recorded it: no worker needs to run, and nothing comes back.
     */
    @SignalMethod(description = "Driver app reports how many minutes away the driver is; last value wins")
    void driverEta(int minutes);
}
