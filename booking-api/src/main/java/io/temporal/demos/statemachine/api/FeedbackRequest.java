package io.temporal.demos.statemachine.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Input of {@link FeedbackWorkflow#collect}: what the feedback child needs from its booking. The booking passes a
 * copy rather than its own ID alone: the child outlives the booking and must not depend on it once started.
 *
 * @param bookingId    business ID of the rated booking
 * @param customerName who is asked to rate the ride
 * @param driverId     the driver being rated
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeedbackRequest(String bookingId, String customerName, String driverId) {
}
