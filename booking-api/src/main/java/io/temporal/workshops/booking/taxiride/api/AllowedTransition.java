package io.temporal.workshops.booking.taxiride.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One edge of the booking state machine: a move the workflow allows, whether or not a given booking ever takes it.
 *
 * @param from   status the move starts from
 * @param to     status the move leads to
 * @param action operator action (an Update) that requests this move, {@code null} when only the workflow itself makes
 *               it: activities done, driver deadline reached, compensations done, failure
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record AllowedTransition(BookingStatus from, BookingStatus to, BookingAction action) {
}
