package io.temporal.workshops.booking.taxiride.frontend;

import io.grpc.StatusRuntimeException;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowServiceException;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JSON endpoints polled by the Alpine.js components of the pages.
 *
 * <p>The records exchanged here use the same Jackson annotations as the Temporal payloads of booking-api:
 * {@code NON_DEFAULT} leaves out {@code null}, {@code false}, {@code 0} and empty values, so the pages treat a
 * missing field as its default (an empty list, {@code false}...), and {@code ignoreUnknown} lets a request carry
 * fields this version does not know yet.
 */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class BookingApiController {
    private static final int RANDOM_BOOKINGS = 10;

    private final BookingService bookingService;

    BookingApiController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    /** Lists bookings; {@code filter} and {@code status} combine with AND. */
    @GetMapping
    BookingList list(
            @RequestParam(defaultValue = "ALL") ListFilter filter,
            @RequestParam(required = false) BookingStatus status) {
        return bookingService.list(filter, status);
    }

    @GetMapping("/{bookingId}")
    BookingDetail detail(@PathVariable String bookingId) {
        return bookingService.detail(bookingId);
    }

    /** Sends an action as an Update: 200 when the workflow accepts it, 409 when its validator rejects it. */
    @PostMapping(path = "/{bookingId}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ActionResult> update(
            @PathVariable String bookingId,
            @PathVariable BookingAction action,
            @RequestBody(required = false) ActionRequest input) {
        var result = bookingService.update(bookingId, action, input == null ? ActionRequest.EMPTY : input);
        var status = result.ok() ? HttpStatus.OK : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(result);
    }

    @PostMapping("/random")
    CreatedBookings createRandom() {
        return bookingService.createRandom(RANDOM_BOOKINGS);
    }

    /** Unknown workflow ID, or an Update sent to a workflow that has already closed. */
    @ExceptionHandler(WorkflowNotFoundException.class)
    ProblemDetail workflowNotFound(WorkflowNotFoundException exception) {
        var workflowId = exception.getExecution().getWorkflowId();
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Workflow " + workflowId + " not found, or already closed");
        problem.setTitle("Workflow not found");
        return problem;
    }

    /** The Temporal server is unreachable or refused the call. */
    @ExceptionHandler({WorkflowServiceException.class, StatusRuntimeException.class})
    ProblemDetail temporalUnavailable(RuntimeException exception) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
        problem.setTitle("Temporal service unavailable");
        return problem;
    }
}
