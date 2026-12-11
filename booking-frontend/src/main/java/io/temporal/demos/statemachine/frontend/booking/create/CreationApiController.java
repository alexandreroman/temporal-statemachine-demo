package io.temporal.demos.statemachine.frontend.booking.create;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** JSON endpoint behind the "Create 10 random bookings" button of the booking list. */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class CreationApiController {
    private static final int RANDOM_BOOKINGS = 10;

    private final CreationService creationService;

    CreationApiController(CreationService creationService) {
        this.creationService = creationService;
    }

    @PostMapping("/random")
    CreatedBookings createRandom() {
        return creationService.createRandom(RANDOM_BOOKINGS);
    }
}
