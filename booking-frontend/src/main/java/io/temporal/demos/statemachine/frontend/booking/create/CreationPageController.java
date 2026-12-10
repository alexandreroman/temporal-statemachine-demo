package io.temporal.demos.statemachine.frontend.booking.create;

import java.time.Instant;
import java.time.ZoneId;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

/** "New booking" page: renders the form, then starts the booking it submits and redirects to its detail page. */
@Controller
class CreationPageController {
    private final CreationService creationService;

    CreationPageController(CreationService creationService) {
        this.creationService = creationService;
    }

    @GetMapping("/bookings/new")
    String newBooking(Model model) {
        // The pickup time input has no zone and the server reads it in its own zone: the form needs the server's
        // offset to fill in "now + N minutes" correctly.
        var offset = ZoneId.systemDefault().getRules().getOffset(Instant.now());
        model.addAttribute("serverUtcOffsetMinutes", offset.getTotalSeconds() / 60);
        // The form draws its ride in the browser, so the dice button can redraw one without reloading the page.
        model.addAttribute("customers", RandomRides.CUSTOMERS);
        model.addAttribute("addresses", RandomRides.ADDRESSES);
        return "new";
    }

    @PostMapping(path = "/bookings", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    String start(@ModelAttribute NewBookingForm form) {
        var bookingId = creationService.start(form);
        return "redirect:/bookings/" + bookingId;
    }
}
