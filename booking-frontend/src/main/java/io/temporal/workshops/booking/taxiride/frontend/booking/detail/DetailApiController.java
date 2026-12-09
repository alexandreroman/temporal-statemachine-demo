package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** JSON endpoint polled by the booking detail page. */
@RestController
@RequestMapping(path = "/api/bookings", produces = MediaType.APPLICATION_JSON_VALUE)
class DetailApiController {
    private final DetailService detailService;

    DetailApiController(DetailService detailService) {
        this.detailService = detailService;
    }

    @GetMapping("/{bookingId}")
    BookingDetail detail(@PathVariable String bookingId) {
        return detailService.detail(bookingId);
    }
}
