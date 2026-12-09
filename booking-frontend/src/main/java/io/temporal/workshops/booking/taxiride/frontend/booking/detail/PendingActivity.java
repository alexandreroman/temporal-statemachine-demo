package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An activity the workflow is waiting for, as reported by {@code describe()}.
 *
 * @param type            activity type, e.g. {@code CapturePayment}
 * @param state           {@code SCHEDULED}, {@code STARTED}...
 * @param attempt         current attempt number, starting at 1
 * @param lastFailure     message of the last failed attempt, {@code null} if none failed
 * @param nextAttemptTime when Temporal retries it, {@code null} if no retry is scheduled
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record PendingActivity(String type, String state, int attempt, String lastFailure, Instant nextAttemptTime) {
}
