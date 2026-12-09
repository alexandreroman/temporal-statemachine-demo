package io.temporal.workshops.booking.taxiride.frontend.booking.list;

import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** JSON endpoint polled by the booking list page. */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class ListApiController {
    private final ListService listService;

    ListApiController(ListService listService) {
        this.listService = listService;
    }

    /** Lists bookings; {@code filter} and {@code status} combine with AND. */
    @GetMapping
    BookingList list(
            @RequestParam(defaultValue = "ALL") ListFilter filter,
            @RequestParam(required = false) BookingStatus status) {
        return listService.list(filter, status);
    }
}
