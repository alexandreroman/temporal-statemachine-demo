package io.temporal.workshops.booking.taxiride.frontend.booking.action;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;

/**
 * Outcome of an action sent as an Update.
 *
 * @param ok      {@code true} when the workflow accepted the Update
 * @param message the new status, or the workflow's rejection message
 * @param status  status returned by the Update, {@code null} when rejected
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record ActionResult(boolean ok, String message, BookingStatus status) {
    static ActionResult accepted(BookingStatus status) {
        return new ActionResult(true, "Booking is now " + status, status);
    }

    static ActionResult rejected(String message) {
        return new ActionResult(false, message, null);
    }
}
