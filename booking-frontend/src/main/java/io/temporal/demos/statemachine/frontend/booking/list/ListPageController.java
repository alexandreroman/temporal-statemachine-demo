package io.temporal.demos.statemachine.frontend.booking.list;

import io.temporal.demos.statemachine.api.BookingStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Booking list page. It renders an empty shell: Alpine.js fetches the data from {@link ListApiController}. */
@Controller
class ListPageController {
    @GetMapping("/")
    String list(Model model) {
        model.addAttribute("statuses", BookingStatus.values());
        return "index";
    }
}
