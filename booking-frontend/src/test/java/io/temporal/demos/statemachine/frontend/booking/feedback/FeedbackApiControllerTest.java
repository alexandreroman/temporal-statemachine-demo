package io.temporal.demos.statemachine.frontend.booking.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

class FeedbackApiControllerTest {
    private static final FeedbackView RATED_VIEW = new FeedbackView(
            new FeedbackRequest("8f3a2c", "Bob Durand", "driver-42"),
            FeedbackState.RATED, 4, "Smooth ride", null, false, null, null);

    private final FeedbackService feedbackService = mock(FeedbackService.class);
    private final MockMvcTester mvc = MockMvcTester.of(new FeedbackApiController(feedbackService));

    @Test
    void feedbackIsReturnedWhileTheChildExists() {
        when(feedbackService.feedback("8f3a2c")).thenReturn(Optional.of(
                new FeedbackDetail("booking-8f3a2c-feedback", "Running", null, null, "http://ui")));

        var result = mvc.get().uri("/api/bookings/8f3a2c/feedback");

        assertThat(result).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.feedbackWorkflowId").isEqualTo("booking-8f3a2c-feedback");
    }

    @Test
    void feedbackIsNotFoundBeforeTheChildStarts() {
        when(feedbackService.feedback("8f3a2c")).thenReturn(Optional.empty());

        assertThat(mvc.get().uri("/api/bookings/8f3a2c/feedback")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void acceptedRatingAnswersOk() {
        when(feedbackService.rate("8f3a2c", 4, "Smooth ride"))
                .thenReturn(Optional.of(RatingResult.accepted(RATED_VIEW)));

        var result = rate("{\"stars\":4,\"comment\":\"Smooth ride\"}");

        assertThat(result).hasStatus(HttpStatus.OK).bodyJson().extractingPath("$.view.stars").isEqualTo(4);
    }

    // Refused by the validator ("Stars must..."), or by the server once the child has closed (the other two): the
    // page shows the message the same way.
    @ParameterizedTest
    @ValueSource(strings = {"Stars must be between 1 and 5", "Ride already rated", "Feedback window closed"})
    void refusedRatingAnswersConflictWithItsMessage(String message) {
        when(feedbackService.rate("8f3a2c", 4, null)).thenReturn(Optional.of(RatingResult.refused(message)));

        var result = rate("{\"stars\":4}");

        assertThat(result).hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.message").isEqualTo(message);
    }

    // The validator decides what a missing rating means, so the endpoint relays it as 0 stars.
    @Test
    void missingStarsAreRelayedAsZero() {
        when(feedbackService.rate("8f3a2c", 0, null))
                .thenReturn(Optional.of(RatingResult.refused("Stars must be between 1 and 5")));

        assertThat(rate("{}")).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void ratingIsNotFoundBeforeTheChildStarts() {
        when(feedbackService.rate("8f3a2c", 5, null)).thenReturn(Optional.empty());

        assertThat(rate("{\"stars\":5}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    private MockMvcTester.MockMvcRequestBuilder rate(String body) {
        return mvc.post()
                .uri("/api/bookings/8f3a2c/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
