package io.temporal.workshops.booking.taxiride.frontend;

import java.util.List;

/**
 * Result of a list call.
 *
 * @param query    the exact visibility query sent to Temporal, shown on the page
 * @param bookings matching bookings, newest first
 */
record BookingList(String query, List<BookingSummary> bookings) {
}
