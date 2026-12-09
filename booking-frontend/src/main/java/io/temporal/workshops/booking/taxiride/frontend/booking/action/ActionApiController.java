package io.temporal.workshops.booking.taxiride.frontend.booking.action;

import io.temporal.workshops.booking.taxiride.api.BookingAction;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** JSON endpoint behind the action buttons of the booking detail page. */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class ActionApiController {
    private final ActionService actionService;

    ActionApiController(ActionService actionService) {
        this.actionService = actionService;
    }

    /** Sends an action as an Update: 200 when the workflow accepts it, 409 when its validator rejects it. */
    @PostMapping(path = "/{bookingId}/{action}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ActionResult> update(
            @PathVariable String bookingId,
            @PathVariable BookingAction action,
            @RequestBody(required = false) ActionRequest input) {
        var result = actionService.update(bookingId, action, input == null ? ActionRequest.EMPTY : input);
        var status = result.ok() ? HttpStatus.OK : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(result);
    }
}
