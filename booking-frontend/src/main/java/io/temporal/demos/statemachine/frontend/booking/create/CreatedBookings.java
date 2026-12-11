package io.temporal.demos.statemachine.frontend.booking.create;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** IDs of the bookings started by "Create 10 random bookings". */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record CreatedBookings(List<String> bookingIds) {
}
