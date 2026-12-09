package io.temporal.workshops.booking.taxiride.frontend;

import java.time.Instant;
import java.time.ZoneId;

import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/** HTML pages. They render an empty shell: Alpine.js components fetch the data from {@link BookingApiController}. */
@Controller
class BookingPageController {

    private final BookingService bookingService;

    BookingPageController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping("/")
    String list(Model model) {
        model.addAttribute("statuses", BookingStatus.values());
        return "index";
    }

    @GetMapping("/bookings/new")
    String newBooking(Model model) {
        // The pickup time input has no zone and the server reads it in its own zone: the form needs the server's
        // offset to fill in "now + N minutes" correctly.
        var offset = ZoneId.systemDefault().getRules().getOffset(Instant.now());
        model.addAttribute("serverUtcOffsetMinutes", offset.getTotalSeconds() / 60);
        return "new";
    }

    @PostMapping(path = "/bookings", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    String start(@ModelAttribute NewBookingForm form) {
        var bookingId = bookingService.start(form);
        return "redirect:/bookings/" + bookingId;
    }

    @GetMapping("/bookings/{bookingId}")
    String detail(@PathVariable String bookingId, Model model) {
        model.addAttribute("bookingId", bookingId);
        return "detail";
    }
}
