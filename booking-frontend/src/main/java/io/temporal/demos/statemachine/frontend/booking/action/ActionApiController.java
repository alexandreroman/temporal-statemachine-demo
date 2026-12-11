package io.temporal.demos.statemachine.frontend.booking.action;

import io.temporal.demos.statemachine.api.BookingAction;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** JSON endpoints behind the action buttons of the booking detail page: four Updates and one Signal. */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class ActionApiController {
    private final ActionService actionService;

    ActionApiController(ActionService actionService) {
        this.actionService = actionService;
    }

    /**
     * Sends an action as an Update: 200 when the workflow accepts it, 409 when its validator rejects it, 404 when the
     * booking is not found, or already closed: the server refuses an Update on a closed workflow before any validator
     * runs. A failed call to the Temporal server answers 503 when it is unreachable, 502 when it refused the call.
     */
    @PostMapping(path = "/{bookingId}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ActionResult> update(
            @PathVariable String bookingId,
            @PathVariable BookingAction action,
            @RequestBody(required = false) ActionRequest input) {
        var result = actionService.update(bookingId, action, input == null ? ActionRequest.EMPTY : input);
        var status = result.ok() ? HttpStatus.OK : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(result);
    }

    /**
     * Sends the driver's ETA as a Signal: 202 with an empty body once the Temporal server has recorded it. There is no
     * booking status to return, since a Signal gets no answer; the page sees the outcome through the Query. 404 when
     * the booking is not found, or already closed.
     */
    @PostMapping(path = "/{bookingId}/signals/driverEta", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> driverEta(@PathVariable String bookingId, @RequestBody DriverEtaRequest input) {
        actionService.driverEta(bookingId, input.minutes());
        return ResponseEntity.accepted().build();
    }
}
