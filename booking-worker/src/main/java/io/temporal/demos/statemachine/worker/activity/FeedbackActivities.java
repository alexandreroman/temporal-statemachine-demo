package io.temporal.demos.statemachine.worker.activity;

import io.temporal.activity.ActivityInterface;

import io.temporal.demos.statemachine.api.FeedbackRequest;

/**
 * Side effects of the feedback workflow. Its own small interface rather than another method on
 * {@link BookingActivities}: the feedback workflow only needs this one, and its stub then offers nothing else.
 */
@ActivityInterface
public interface FeedbackActivities {
    /** Asks the customer, once, to rate the ride before the feedback window closes. */
    void remindToRate(FeedbackRequest request);
}
