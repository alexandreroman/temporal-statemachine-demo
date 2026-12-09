package io.temporal.workshops.booking.taxiride.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One step of the booking timeline.
 *
 * @param from   previous status, {@code null} for the first transition
 * @param to     new status
 * @param at     when it happened, in workflow time
 * @param reason human-readable cause
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Transition(BookingStatus from, BookingStatus to, Instant at, String reason) {
}
