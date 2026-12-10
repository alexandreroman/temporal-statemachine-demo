package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLED;
import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLING;
import static io.temporal.demos.statemachine.api.BookingStatus.COMPLETED;
import static io.temporal.demos.statemachine.api.BookingStatus.CONFIRMED;
import static io.temporal.demos.statemachine.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.demos.statemachine.api.BookingStatus.PICKED_UP;
import static io.temporal.demos.statemachine.api.BookingStatus.REQUESTED;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.temporal.activity.ActivityOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Saga;
import io.temporal.workflow.TimerOptions;
import io.temporal.workflow.Workflow;

import io.temporal.demos.statemachine.api.BookingAction;
import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingView;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.Transition;
import io.temporal.demos.statemachine.worker.activity.BookingActivities;

/**
 * One booking, from request to completion or cancellation, written as plain sequential code.
 *
 * <p><b>Determinism.</b> After a worker restart, Temporal rebuilds this object by replaying the history: the code runs
 * again and receives the recorded activity results instead of calling the activities again. To reach the same state on
 * every replay, workflow code must be deterministic: time comes from {@code Workflow.currentTimeMillis()}, waiting from
 * {@code Workflow.await}, and every I/O goes through an activity. No {@code Instant.now()}, {@code Random}, threads,
 * I/O or Spring beans here.
 */
@WorkflowImpl(taskQueues = Bookings.TASK_QUEUE)
public class BookingWorkflowImpl implements BookingWorkflow {
    // Each activity gets a summary, shown on its event in the Temporal UI timeline. The options are null on purpose:
    // the stub then keeps the worker default activity options (timeouts, retries, see BookingActivityOptions) and
    // layers each summary on top of them. Passing ActivityOptions instead would replace those defaults entirely.
    // The keys are activity type names: the method names, capitalized.
    private final BookingActivities activities = Workflow.newActivityStub(BookingActivities.class, null, Map.of(
            "ReserveWithSupplier", withSummary("Reserve taxi with supplier"),
            "CapturePayment", withSummary("Capture payment"),
            "RefundPayment", withSummary("Refund payment (compensation)"),
            "CancelWithSupplier", withSummary("Cancel with supplier (compensation)")));

    // The booking state is held in plain fields. Replay rebuilds them, so there is no table to keep in sync.
    private final List<Transition> timeline = new ArrayList<>();
    private final List<String> compensations = new ArrayList<>();
    private BookingRequest request;
    private BookingStatus status;
    private String driverId;
    private String failureReason;

    @Override
    public BookingStatus book(BookingRequest request) {
        this.request = request;
        transitionTo(REQUESTED, "Booking requested");

        // Saga: each step that succeeds registers how to undo it. Compensations run in reverse order.
        var saga = new Saga(new Saga.Options.Builder().build());
        try {
            activities.reserveWithSupplier(request);
            saga.addCompensation(() -> {
                activities.cancelWithSupplier(request);
                compensations.add("cancelWithSupplier");
            });
            // A cancel Update may have arrived while the activity was running: honour it before the next step.
            if (status == CANCELLING) {
                return compensate(saga);
            }

            activities.capturePayment(request);
            saga.addCompensation(() -> {
                activities.refundPayment(request);
                compensations.add("refundPayment");
            });
            if (status == CANCELLING) {
                return compensate(saga);
            }
        } catch (ActivityFailure e) {
            // Only non-retryable failures end up here: Temporal keeps retrying the others until they succeed.
            failureReason = originalMessage(e);
            return compensate(saga);
        }

        transitionTo(CONFIRMED, "Supplier reserved and payment captured");
        notifyCustomer("Notify customer: booking confirmed", "Your booking is confirmed");

        // Durable timer: it is stored by the Temporal server, not held in this JVM. If the worker restarts, the wait
        // goes on where it stopped, so no booking can stay forgotten in CONFIRMED.
        var deadlineTimer = TimerOptions.newBuilder().setSummary("Driver assignment deadline").build();
        Workflow.await(timeUntilDeadline(), deadlineTimer, () -> status != CONFIRMED);
        // Decide from the state, not from the timer result. After a worker restart, the fired timer and pending
        // Updates can arrive in the same workflow task: the handlers may already have assigned a driver or cancelled
        // the booking when the timer is seen as fired. Only a booking still CONFIRMED has missed its deadline.
        if (status == CONFIRMED) {
            failureReason = "No driver assigned before the deadline";
            return compensate(saga);
        }

        // From here, the Update handlers move the booking along the ride; this method only waits for the outcome.
        Workflow.await(() -> status == COMPLETED || status == CANCELLING);
        if (status == CANCELLING) {
            return compensate(saga);
        }
        notifyCustomer("Notify customer: ride completed", "Thank you for riding with us");
        return COMPLETED;
    }

    @Override
    public BookingView view() {
        return new BookingView(
                request,
                status,
                driverId,
                List.copyOf(timeline),
                List.copyOf(compensations),
                failureReason,
                BookingTransitions.availableActions(status),
                // A read-only constant: a Query is never recorded in the history, so this has no effect on
                // determinism. Whichever worker answers the Query describes its own table; with Worker Versioning,
                // a booking pinned to an older build is queried on that build and describes the table it runs.
                BookingTransitions.allTransitions());
    }

    // Validators run before an Update is written to the history. When one throws, the caller receives the message
    // and the history stays untouched. They must only read the state, never change it.

    @Override
    public void validateDriverAssigned(String driverId) {
        BookingTransitions.checkAllowed(status, BookingAction.ASSIGN_DRIVER);
        if (driverId == null || driverId.isBlank()) {
            throw new IllegalArgumentException("Cannot assign a driver: driver ID is required");
        }
    }

    @Override
    public BookingStatus driverAssigned(String driverId) {
        this.driverId = driverId;
        transitionTo(DRIVER_ASSIGNED, "Driver " + driverId + " assigned");
        return status;
    }

    @Override
    public void validatePickUp() {
        BookingTransitions.checkAllowed(status, BookingAction.PICK_UP);
    }

    @Override
    public BookingStatus pickUp() {
        transitionTo(PICKED_UP, "Customer picked up");
        return status;
    }

    @Override
    public void validateDropOff() {
        BookingTransitions.checkAllowed(status, BookingAction.DROP_OFF);
    }

    @Override
    public BookingStatus dropOff() {
        transitionTo(COMPLETED, "Customer dropped off");
        return status;
    }

    @Override
    public void validateCancel(String reason) {
        BookingTransitions.checkAllowed(status, BookingAction.CANCEL);
    }

    @Override
    public BookingStatus cancel(String reason) {
        failureReason = (reason == null || reason.isBlank()) ? "Cancelled on request" : reason;
        transitionTo(CANCELLING, "Cancellation requested: " + failureReason);
        // The main method runs the compensations, between two of its steps. This handler only waits for them, so the
        // caller gets CANCELLED back once the refund and the supplier cancellation are done.
        Workflow.await(() -> status == CANCELLED);
        return CANCELLED;
    }

    /**
     * Runs the registered compensations and ends the booking. Only the main method calls it, so a cancel Update and a
     * failure can never undo the same step twice.
     */
    private BookingStatus compensate(Saga saga) {
        if (status != CANCELLING) {
            transitionTo(CANCELLING, failureReason);
        }
        saga.compensate();
        transitionTo(CANCELLED, "Compensations done");
        notifyCustomer("Notify customer: booking cancelled", "Your booking is cancelled: " + failureReason);
        // A cancel Update may still be waiting to return its answer: let it finish before the workflow completes.
        Workflow.await(Workflow::isEveryHandlerFinished);
        return CANCELLED;
    }

    private void transitionTo(BookingStatus target, String reason) {
        // The workflow obeys the same table as the validators. Breaking it is a bug: throwing fails the workflow task,
        // which Temporal retries, so the booking waits for a code fix instead of reaching a corrupted state.
        if (status != null && !BookingTransitions.isAllowed(status, target)) {
            throw new IllegalStateException("Illegal transition from " + status + " to " + target);
        }
        var at = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        timeline.add(new Transition(status, target, at, reason));
        status = target;
        // The Temporal UI shows this text on the workflow page. It is not stored in the history: the UI reads it
        // through the built-in __temporal_workflow_metadata Query, answered by a running worker from the state it
        // rebuilt from the history. With no worker running, the UI cannot show it.
        Workflow.setCurrentDetails(currentDetails());
        // Visibility: lets the frontend list and filter bookings by status without querying each workflow.
        Workflow.upsertTypedSearchAttributes(Bookings.BOOKING_STATUS.valueSet(target.name()));
    }

    /** What the booking is doing or waiting for, in Markdown, as the Temporal UI shows it. */
    private String currentDetails() {
        var next = switch (status) {
            case REQUESTED -> "Reserving the taxi with the supplier, then capturing the payment.";
            case CONFIRMED -> "Waiting for a driver until " + request.deadline().truncatedTo(ChronoUnit.SECONDS)
                    + ". Past it, the booking is cancelled and refunded.";
            case DRIVER_ASSIGNED -> "Driver " + driverId + " is on the way. Waiting for the pick-up.";
            case PICKED_UP -> "Ride in progress. Waiting for the drop-off.";
            case COMPLETED -> "Ride completed.";
            case CANCELLING -> "Undoing the steps already done. Reason: " + failureReason;
            case CANCELLED -> "Booking cancelled: " + failureReason;
        };
        return "**Status:** " + status + "\n\n" + next;
    }

    private void notifyCustomer(String summary, String message) {
        // The same activity sends three different messages: a stub per call gives each its own summary. Creating a
        // stub is not recorded in the history, so it is cheap and keeps the workflow deterministic.
        var notifier = Workflow.newActivityStub(BookingActivities.class, null, Map.of(
                "NotifyCustomer", withSummary(summary)));
        notifier.notifyCustomer(request, message);
    }

    private static ActivityOptions withSummary(String summary) {
        return ActivityOptions.newBuilder().setSummary(summary).build();
    }

    private Duration timeUntilDeadline() {
        var now = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        var remaining = Duration.between(now, request.deadline());
        if (remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining;
    }

    private static String originalMessage(ActivityFailure failure) {
        // The ActivityFailure wraps the failure thrown by the activity; its own message only names the activity.
        if (failure.getCause() instanceof ApplicationFailure applicationFailure) {
            return applicationFailure.getOriginalMessage();
        }
        return failure.getMessage();
    }
}
