package io.temporal.demos.statemachine.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Snapshot of a feedback request returned by the {@link FeedbackWorkflow#view()} Query and by the
 * {@link FeedbackWorkflow#rate} Update.
 *
 * @param request      the original request
 * @param state        current state
 * @param stars        the rating, from 1 to 5; 0 until rated, which {@code NON_DEFAULT} leaves out of the payload
 * @param comment      the customer's comment, {@code null} when none was given
 * @param ratedAt      when the rating was accepted, in workflow time; {@code null} until rated
 * @param reminderSent whether the customer was reminded to rate the ride
 * @param remindAt     when the reminder is due if no rating has arrived by then
 * @param deadline     when the feedback window closes: past it, the workflow expires
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeedbackView(
        FeedbackRequest request,
        FeedbackState state,
        int stars,
        String comment,
        Instant ratedAt,
        boolean reminderSent,
        Instant remindAt,
        Instant deadline) {
}
