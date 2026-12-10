package io.temporal.demos.statemachine.frontend.booking.feedback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.demos.statemachine.api.FeedbackView;

/**
 * Outcome of a rating sent as the {@code rate} Update.
 *
 * @param ok      {@code true} when the feedback workflow accepted the rating
 * @param message what happened: the rating recorded, or why it was refused
 * @param view    the feedback workflow's state returned by the Update, {@code null} when refused
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record RatingResult(boolean ok, String message, FeedbackView view) {
    static RatingResult accepted(FeedbackView view) {
        return new RatingResult(true, "Ride rated " + view.stars() + "/5", view);
    }

    static RatingResult refused(String message) {
        return new RatingResult(false, message, null);
    }
}
