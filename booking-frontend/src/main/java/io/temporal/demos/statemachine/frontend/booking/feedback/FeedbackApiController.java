package io.temporal.demos.statemachine.frontend.booking.feedback;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * JSON endpoints behind the "Rate the ride" card of the booking detail page. They are addressed by booking ID, as the
 * page knows it; the service finds the feedback child workflow from the booking.
 */
@RestController
@RequestMapping(path = "/api/bookings/{bookingId}/feedback", produces = MediaType.APPLICATION_JSON_VALUE)
class FeedbackApiController {
    private final FeedbackService feedbackService;

    FeedbackApiController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    /**
     * Polled by the card: 404 for an unknown booking or while it has no feedback child, 503 while no worker has
     * answered the Query that finds the child's ID or the Temporal server is unreachable, 502 when that Query failed
     * in the workflow or the server refused a call.
     */
    @GetMapping
    FeedbackDetail feedback(@PathVariable String bookingId) {
        return feedbackService.feedback(bookingId).orElseThrow(() -> noFeedback(bookingId));
    }

    /**
     * Sends a rating as the {@code rate} Update: 200 when the feedback workflow accepts it, 409 when it refuses it
     * (its validator, or the server once the workflow has closed). Finding the child fails like in
     * {@link #feedback(String)}: 404, 503 or 502.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<RatingResult> rate(@PathVariable String bookingId, @RequestBody RatingRequest input) {
        var result = feedbackService.rate(bookingId, input.stars(), input.comment())
                .orElseThrow(() -> noFeedback(bookingId));
        var status = result.ok() ? HttpStatus.OK : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(result);
    }

    // Spring answers a ResponseStatusException with a problem detail, like the Temporal errors of the other
    // endpoints.
    private static ResponseStatusException noFeedback(String bookingId) {
        return new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Booking " + bookingId + " has no feedback workflow yet");
    }
}
