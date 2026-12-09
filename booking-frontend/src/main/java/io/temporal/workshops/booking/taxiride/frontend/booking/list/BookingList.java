package io.temporal.workshops.booking.taxiride.frontend.booking.list;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Result of a list call.
 *
 * @param query    the exact visibility query sent to Temporal, shown on the page
 * @param bookings matching bookings, newest first
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record BookingList(String query, List<BookingSummary> bookings) {
}
