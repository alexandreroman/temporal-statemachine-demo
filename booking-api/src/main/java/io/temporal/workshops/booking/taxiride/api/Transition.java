package io.temporal.workshops.booking.taxiride.api;

import java.time.Instant;

/**
 * One step of the booking timeline.
 *
 * @param from   previous status, {@code null} for the first transition
 * @param to     new status
 * @param at     when it happened, in workflow time
 * @param reason human-readable cause
 */
public record Transition(BookingStatus from, BookingStatus to, Instant at, String reason) {
}
