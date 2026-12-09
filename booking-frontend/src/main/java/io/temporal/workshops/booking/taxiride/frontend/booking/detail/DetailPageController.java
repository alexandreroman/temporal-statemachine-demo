package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Booking detail page. It renders an empty shell: Alpine.js fetches the data from {@link DetailApiController}. */
@Controller
class DetailPageController {
    @GetMapping("/bookings/{bookingId}")
    String detail(@PathVariable String bookingId, Model model) {
        model.addAttribute("bookingId", bookingId);
        return "detail";
    }
}
