package io.temporal.workshops.booking.taxiride.frontend;

import java.util.List;

/** IDs of the bookings started by "Create random bookings". */
record CreatedBookings(List<String> bookingIds) {
}
