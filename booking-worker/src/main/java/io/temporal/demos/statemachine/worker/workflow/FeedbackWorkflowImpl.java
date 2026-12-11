package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.FeedbackState.EXPIRED;
import static io.temporal.demos.statemachine.api.FeedbackState.RATED;
import static io.temporal.demos.statemachine.api.FeedbackState.WAITING;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import io.temporal.activity.ActivityOptions;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.TimerOptions;
import io.temporal.workflow.Workflow;

import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.worker.activity.FeedbackActivities;

/**
 * Feedback on one completed ride: waits for the rating, reminds the customer once, and gives up past the deadline.
 *
 * <p>The booking starts it as a child workflow and completes without waiting for it, so this workflow lives on its
 * own: it has its own ID, history and timers, and it follows the same determinism rules as
 * {@link BookingWorkflowImpl}.
 */
@WorkflowImpl(taskQueues = Bookings.TASK_QUEUE)
public class FeedbackWorkflowImpl implements FeedbackWorkflow {
    // Demo-sized delays, so a rating can expire during a talk. A real app would remind after hours and close the
    // window after days: durable timers cost nothing while they wait, whatever their length.
    static final Duration REMINDER_DELAY = Duration.ofSeconds(30);
    static final Duration FEEDBACK_WINDOW = Duration.ofMinutes(2);

    // Null options keep the worker default activity options (see BookingActivityOptions); only the summary is added.
    private final FeedbackActivities activities = Workflow.newActivityStub(FeedbackActivities.class, null, Map.of(
            "RemindToRate", ActivityOptions.newBuilder().setSummary("Remind customer to rate the ride").build()));

    private FeedbackRequest request;
    private FeedbackState state = WAITING;
    private int stars;
    private String comment;
    private Instant ratedAt;
    private boolean reminderSent;
    private Instant remindAt;
    private Instant deadline;

    @Override
    public FeedbackState collect(FeedbackRequest request) {
        this.request = request;
        var startedAt = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        remindAt = startedAt.plus(REMINDER_DELAY);
        deadline = startedAt.plus(FEEDBACK_WINDOW);
        Workflow.setCurrentDetails(currentDetails());

        // Each wait ends early when the rate Update arrives; the timer only decides what happens without a rating.
        var reminderTimer = TimerOptions.newBuilder().setSummary("Reminder delay").build();
        Workflow.await(REMINDER_DELAY, reminderTimer, () -> state == RATED);
        if (state != RATED) {
            activities.remindToRate(request);
            reminderSent = true;
            Workflow.setCurrentDetails(currentDetails());

            var deadlineTimer = TimerOptions.newBuilder().setSummary("Feedback deadline").build();
            Workflow.await(timeUntilDeadline(), deadlineTimer, () -> state == RATED);
        }
        // Decide from the state, not from the timer: a rating handled in the same workflow task as the fired timer
        // still counts.
        if (state != RATED) {
            state = EXPIRED;
            Workflow.setCurrentDetails(currentDetails());
        }
        // Completing while an Update handler still runs would drop its caller's answer. Once the request is recorded,
        // the rate handler never waits, so this is a guard, the same one BookingWorkflowImpl takes before it ends.
        Workflow.await(Workflow::isEveryHandlerFinished);
        return state;
    }

    @Override
    public FeedbackView view() {
        return new FeedbackView(request, state, stars, comment, ratedAt, reminderSent, remindAt, deadline);
    }

    // Like the booking validators: it runs before the Update is written to the history and only reads the state.
    // Once the workflow has completed, the server itself refuses the Update and this validator never runs.
    @Override
    public void validateRate(int stars, String comment) {
        if (state == EXPIRED) {
            throw new IllegalStateException(FEEDBACK_WINDOW_CLOSED);
        }
        if (state == RATED) {
            throw new IllegalStateException(RIDE_ALREADY_RATED);
        }
        if (stars < 1 || stars > 5) {
            throw new IllegalArgumentException("Stars must be between 1 and 5");
        }
    }

    @Override
    public FeedbackView rate(int stars, String comment) {
        // Record the rating before any wait. Several Updates can arrive in the same workflow task, and each validator
        // runs once the previous handler has blocked: a handler that waited before setting RATED would let a second
        // rating pass the validator too.
        this.stars = stars;
        // NON_DEFAULT leaves an empty comment out of the payload: store "no comment" as null from the start.
        this.comment = (comment == null || comment.isBlank()) ? null : comment.strip();
        ratedAt = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        state = RATED;
        // An Update that arrives with the very first workflow task is handled before the main method has run: wait
        // until collect() has recorded the request, so the view and the details below are complete.
        Workflow.await(() -> request != null);
        Workflow.setCurrentDetails(currentDetails());
        return view();
    }

    /** What the feedback request is waiting for, in Markdown, as the Temporal UI shows it. */
    private String currentDetails() {
        var next = switch (state) {
            case WAITING -> waitingDetails();
            case RATED -> "Rated " + stars + "/5 by " + request.customerName() + ".";
            case EXPIRED -> "No rating before " + deadline.truncatedTo(ChronoUnit.SECONDS)
                    + ": the feedback window is closed.";
        };
        return "**State:** " + state + "\n\n" + next;
    }

    private String waitingDetails() {
        var until = "Waiting for " + request.customerName() + " to rate the ride with driver " + request.driverId()
                + " until " + deadline.truncatedTo(ChronoUnit.SECONDS) + ".";
        if (reminderSent) {
            return until + " Reminder sent.";
        }
        return until + " Reminder due at " + remindAt.truncatedTo(ChronoUnit.SECONDS) + ".";
    }

    private Duration timeUntilDeadline() {
        var now = Instant.ofEpochMilli(Workflow.currentTimeMillis());
        var remaining = Duration.between(now, deadline);
        if (remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining;
    }
}
