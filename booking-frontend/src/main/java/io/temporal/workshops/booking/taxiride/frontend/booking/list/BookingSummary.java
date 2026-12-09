package io.temporal.workshops.booking.taxiride.frontend.booking.list;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;

/**
 * One row of the booking list, built from visibility data only (memo and search attributes).
 *
 * @param bookingStatus   value of the {@code BookingStatus} search attribute, {@code null} until the workflow sets it
 * @param executionStatus Temporal execution status, e.g. {@code Running} or {@code Completed}
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record BookingSummary(
        String bookingId,
        String customerName,
        Instant pickupTime,
        BookingStatus bookingStatus,
        String executionStatus,
        Instant startedAt) {
}
