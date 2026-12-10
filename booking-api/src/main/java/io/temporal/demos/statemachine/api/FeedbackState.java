package io.temporal.demos.statemachine.api;

/** Lifecycle of a {@link FeedbackWorkflow}: it waits for a rating, then ends rated or expired. */
public enum FeedbackState {
    /** Waiting for the customer's rating; a reminder may already have been sent. */
    WAITING,
    /** The customer rated the ride: the workflow completes. */
    RATED,
    /** No rating before the deadline: the workflow completes without one. */
    EXPIRED
}
