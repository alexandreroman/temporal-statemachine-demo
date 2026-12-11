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
import io.temporal.api.enums.v1.ParentClosePolicy;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.ApplicationFailure;
import io.temporal.failure.ChildWorkflowFailure;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Async;
import io.temporal.workflow.ChildWorkflowOptions;
import io.temporal.workflow.Saga;
import io.temporal.workflow.TimerOptions;
import io.temporal.workflow.Workflow;
import org.slf4j.Logger;

import io.temporal.demos.statemachine.api.BookingAction;
import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingView;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.DriverEta;
import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.api.ReceivedSignal;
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
    // Workflow.getLogger, not LoggerFactory: it stays silent while the worker replays, so a log line shows up once.
    private static final Logger LOGGER = Workflow.getLogger(BookingWorkflowImpl.class);

    // Each activity gets a summary, shown on its event in the Temporal UI timeline. The options are null on purpose:
    // the stub then keeps the worker default activity options (timeouts, retries, see BookingActivityOptions) and
    // layers each summary on top of them. Passing ActivityOptions instead would replace those defaults entirely.
    // The keys are activity type names: the method names, capitalized.
    private final BookingActivities activities = Workflow.newActivityStub(BookingActivities.class, null, Map.of(
            "ReserveWithSupplier", withSummary("Reserve taxi with supplier"),
            "CapturePayment", withSummary("Capture payment"),
            "RefundPayment", withSummary("Refund payment (compensation)"),
            "CancelWithSupplier", withSummary("Cancel with supplier (compensation)")));

    // The booking state is held in plain fields; replay rebuilds them from the history.
    private final List<Transition> timeline = new ArrayList<>();
    private final List<String> compensations = new ArrayList<>();
    private final List<ReceivedSignal> signals = new ArrayList<>();
    private BookingRequest request;
    private BookingStatus status;
    private String driverId;
    private String failureReason;
    private DriverEta driverEta;
    private String feedbackWorkflowId;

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
            // Only non-retryable failures end up here: Temporal keeps retrying the others until they succeed. A cancel
            // Update accepted while the activity ran has already given its reason: the booking reports that one.
            if (status != CANCELLING) {
                failureReason = originalMessage(e);
            }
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
        startFeedback();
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
                BookingTransitions.allTransitions(),
                // An ETA only means something while the driver is on the way: not once picked up or cancelled.
                status == DRIVER_ASSIGNED ? driverEta : null,
                List.copyOf(signals),
                feedbackWorkflowId);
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

    // A Signal has no validator and no caller waiting for an answer: the server records it in the history whatever
    // happens, then this handler decides whether to use it. So it never throws. In a Java signal handler, an
    // unexpected exception (a RuntimeException, say) fails the workflow task, which Temporal retries until a code fix
    // ships, and an ApplicationFailure would even fail the whole workflow: either way the Signal is not "rejected".
    // An unusable value is recorded as ignored instead. Nor does it call transitionTo: a Signal reports a fact, and
    // the status only moves through Updates and the workflow's own steps.
    @Override
    public void driverEta(int minutes) {
        var at = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        var argument = String.valueOf(minutes);
        // Its position among the transitions, rather than its time: everything handled in one workflow task (after a
        // worker restart, a held Update and this Signal, say) gets the same workflow time.
        var afterTransitions = timeline.size();
        var ignoredBecause = reasonToIgnoreDriverEta(minutes);
        if (ignoredBecause != null) {
            signals.add(new ReceivedSignal(
                    "driverEta", at, argument, false, "Ignored: " + ignoredBecause, afterTransitions));
            return;
        }
        driverEta = new DriverEta(minutes, at);
        signals.add(new ReceivedSignal(
                "driverEta", at, argument, true, "Driver " + minutes + " min away", afterTransitions));
        Workflow.setCurrentDetails(currentDetails());
    }

    /** Why a driver ETA cannot be used now, or {@code null} when it can. */
    private String reasonToIgnoreDriverEta(int minutes) {
        // A Signal sent with Signal-With-Start is handled before the main method has recorded its first transition.
        if (status == null) {
            return "booking not started yet";
        }
        if (status != DRIVER_ASSIGNED) {
            return "booking is " + status;
        }
        if (minutes < 0) {
            return "minutes must be 0 or more";
        }
        return null;
    }

    /**
     * Starts the {@link FeedbackWorkflow} child that collects the customer's rating, and returns once it has started.
     * The child outlives this booking: the rating may come long after the booking has completed.
     */
    private void startFeedback() {
        // Versioning: this step adds commands to the completed path. Bookings that reached it before this change have
        // no child in their history, and replaying them (a Query on a closed booking, a worker restart) must issue the
        // same commands as recorded. getVersion records a marker in new histories and returns 1; for a history that
        // went past this point without the marker, it returns DEFAULT_VERSION, and the booking completes as it did.
        var version = Workflow.getVersion("feedback-child", Workflow.DEFAULT_VERSION, 1);
        if (version == Workflow.DEFAULT_VERSION) {
            return;
        }

        var options = ChildWorkflowOptions.newBuilder()
                // Derived from the booking: anyone can find the feedback by ID, without asking the booking.
                .setWorkflowId(Bookings.feedbackWorkflowId(request.bookingId()))
                .setTaskQueue(Bookings.TASK_QUEUE)
                // ABANDON lets the child run on once this booking completes. The default policy, TERMINATE, would
                // stop it as soon as the booking returns.
                .setParentClosePolicy(ParentClosePolicy.PARENT_CLOSE_POLICY_ABANDON)
                // Shown by the Temporal UI on the child workflow, like an activity summary.
                .setStaticSummary("Collect the customer's rating")
                .build();
        var feedback = Workflow.newChildWorkflowStub(FeedbackWorkflow.class, options);
        Async.procedure(feedback::collect, new FeedbackRequest(request.bookingId(), request.customerName(), driverId));
        // Wait for the child to start, not for its result. With ABANDON, a booking that completes before the server
        // has recorded the child's start may leave the child never started. The rating itself can take days: the
        // booking does not wait for it.
        try {
            var execution = Workflow.getWorkflowExecution(feedback).get();
            feedbackWorkflowId = execution.getWorkflowId();
        } catch (ChildWorkflowFailure e) {
            // The child could not start, e.g. a workflow with its ID is already running. The ride is done and the
            // feedback is an optional follow-up: the booking still completes, without a feedback workflow.
            LOGGER.atWarn()
                    .setMessage("Feedback workflow not started")
                    .addKeyValue("bookingId", request.bookingId())
                    .setCause(e)
                    .log();
        }
        Workflow.setCurrentDetails(currentDetails());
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
            case DRIVER_ASSIGNED -> driverOnTheWay() + " Waiting for the pick-up.";
            case PICKED_UP -> "Ride in progress. Waiting for the drop-off.";
            case COMPLETED -> rideCompleted();
            case CANCELLING -> "Undoing the steps already done. Reason: " + failureReason;
            case CANCELLED -> "Booking cancelled: " + failureReason;
        };
        return "**Status:** " + status + "\n\n" + next;
    }

    private String rideCompleted() {
        if (feedbackWorkflowId == null) {
            return "Ride completed.";
        }
        return "Ride completed. The child workflow `" + feedbackWorkflowId + "` collects the customer's rating and"
                + " keeps running after this booking closes.";
    }

    private String driverOnTheWay() {
        if (driverEta == null) {
            return "Driver " + driverId + " is on the way.";
        }
        return "Driver " + driverId + " is on the way, about " + driverEta.minutes() + " min away (reported at "
                + driverEta.reportedAt().truncatedTo(ChronoUnit.SECONDS) + ").";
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
