package io.temporal.demos.statemachine.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One Signal received by the booking. Every Signal is listed, applied or not: the Temporal history records it
 * either way, and the view shows the same.
 *
 * @param name             Signal name, e.g. {@code driverEta}
 * @param at               when the workflow handled it, in workflow time
 * @param argument         the value as sent, e.g. {@code "5"}
 * @param applied          whether the workflow took it into account
 * @param note             human-readable outcome, e.g. "Driver 5 min away" or "Ignored: booking is PICKED_UP"
 * @param afterTransitions how many transitions the timeline held when the Signal was handled: where it belongs among
 *                         them. Its time cannot tell, since every event handled in one workflow task gets the same
 *                         workflow time
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReceivedSignal(
        String name, Instant at, String argument, boolean applied, String note, int afterTransitions) {
}
