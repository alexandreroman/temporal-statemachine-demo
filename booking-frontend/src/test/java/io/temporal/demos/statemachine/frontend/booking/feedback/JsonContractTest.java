package io.temporal.demos.statemachine.frontend.booking.feedback;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class JsonContractTest {
    // Strict on purpose: only the annotation can make the record tolerant.
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    void refusedResultLeavesOutDefaultValues() {
        var json = MAPPER.writeValueAsString(RatingResult.refused("Ride already rated"));

        assertThat(json).isEqualTo("{\"message\":\"Ride already rated\"}");
    }

    @Test
    void ratingRequestIgnoresUnknownFields() {
        var request = MAPPER.readValue("{\"stars\":4,\"comment\":\"Smooth ride\",\"tip\":5}", RatingRequest.class);

        assertThat(request).isEqualTo(new RatingRequest(4, "Smooth ride"));
    }

    // NON_DEFAULT leaves out 0 when writing: a missing field must read back as 0, which the validator refuses.
    @Test
    void ratingRequestWithoutStarsMeansZero() {
        assertThat(MAPPER.readValue("{}", RatingRequest.class)).isEqualTo(new RatingRequest(0, null));
    }

    // The page reads a missing stars as 0 and a missing reminderSent as false: both are left out while waiting.
    @Test
    void waitingFeedbackLeavesOutTheRatingAndTheReminder() {
        var view = new FeedbackView(
                new FeedbackRequest("8f3a2c", "Bob Durand", "driver-42"),
                FeedbackState.WAITING,
                0,
                null,
                null,
                false,
                Instant.parse("2026-12-09T10:16:00Z"),
                Instant.parse("2026-12-09T10:17:30Z"));
        var detail = new FeedbackDetail("booking-8f3a2c-feedback", "Running", view, null, "http://ui");

        assertThat(MAPPER.writeValueAsString(detail)).isEqualTo("{\"feedbackWorkflowId\":\"booking-8f3a2c-feedback\","
                + "\"executionStatus\":\"Running\",\"view\":{\"request\":{\"bookingId\":\"8f3a2c\","
                + "\"customerName\":\"Bob Durand\",\"driverId\":\"driver-42\"},\"state\":\"WAITING\","
                + "\"remindAt\":\"2026-12-09T10:16:00Z\",\"deadline\":\"2026-12-09T10:17:30Z\"},"
                + "\"temporalUiUrl\":\"http://ui\"}");
    }
}
