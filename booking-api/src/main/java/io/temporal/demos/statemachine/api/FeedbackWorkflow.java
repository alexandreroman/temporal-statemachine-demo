package io.temporal.demos.statemachine.api;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.UpdateMethod;
import io.temporal.workflow.UpdateValidatorMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Collects the customer's rating of a completed ride, as a child workflow of its {@link BookingWorkflow}.
 *
 * <p><b>A child workflow, not an activity.</b> A child workflow is for work with its own ID, its own history, its
 * own duration and its own close policy; activities are how a workflow organises its code and side effects. Feedback
 * qualifies on all four: it is addressed by an ID derived from the booking ({@link Bookings#feedbackWorkflowId}),
 * it waits minutes (days in a real app) after the ride, and the booking starts it with the {@code ABANDON} parent
 * close policy, so the booking completes at once while this workflow keeps running on its own. Its history stays
 * small and separate from the booking's.
 *
 * <p><b>An Update to rate.</b> A rating can be refused (out of range, already rated, window closed) and the customer
 * expects an answer, so {@link #rate} is an Update with a validator, like the booking's operator actions: a refused
 * rating returns the validator's message and leaves no trace in the history.
 *
 * <p><b>Its own lifecycle.</b> The workflow waits for the rating, sends one reminder when none has arrived after a
 * while, and completes as {@link FeedbackState#EXPIRED} once its deadline passes. Once completed, it accepts no
 * Update at all: the Temporal server refuses it before any validator runs.
 */
@WorkflowInterface
public interface FeedbackWorkflow {
    /**
     * Refusal of a second rating. The validator gives it while the workflow runs; once the workflow has closed, the
     * server refuses the Update itself and the frontend gives the same text, read from the workflow's result.
     */
    String RIDE_ALREADY_RATED = "Ride already rated";

    /** Refusal of a rating past the deadline; given by the validator, or by the frontend once the workflow closed. */
    String FEEDBACK_WINDOW_CLOSED = "Feedback window closed";

    /** Waits for the rating and returns the final state, {@code RATED} or {@code EXPIRED}. */
    @WorkflowMethod
    FeedbackState collect(FeedbackRequest request);

    /** Current state of the feedback request; read-only, never recorded in the history. */
    @QueryMethod(description = "Current state of the feedback request: rating, reminder and deadline")
    FeedbackView view();

    /** Rates the ride and returns the view with the accepted rating; the workflow then completes as {@code RATED}. */
    @UpdateMethod(description = "Rate the ride from 1 to 5 stars, with an optional comment; one rating per ride")
    FeedbackView rate(int stars, String comment);

    @UpdateValidatorMethod(updateName = "rate")
    void validateRate(int stars, String comment);
}
