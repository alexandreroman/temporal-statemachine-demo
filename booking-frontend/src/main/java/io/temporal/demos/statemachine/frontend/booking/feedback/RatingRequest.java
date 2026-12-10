package io.temporal.demos.statemachine.frontend.booking.feedback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/**
 * Body of a rating sent from the detail page. Any value is relayed as-is, 0 or 7 stars included: the feedback
 * workflow's validator decides whether to accept it.
 *
 * @param stars   the rating, expected from 1 to 5
 * @param comment optional comment, {@code null} when none was typed
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record RatingRequest(
        // Jackson 3 refuses a missing or null primitive by default: AS_EMPTY reads it as 0, like any missing field.
        @JsonSetter(nulls = Nulls.AS_EMPTY) int stars,
        String comment) {
}
