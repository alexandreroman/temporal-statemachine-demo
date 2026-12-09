package io.temporal.workshops.booking.taxiride.frontend.booking.create;

import java.time.LocalDateTime;

import org.springframework.format.annotation.DateTimeFormat;

/**
 * Fields of the "New booking" form.
 *
 * @param pickupTime value of a {@code datetime-local} input: no zone, read in the server's zone
 */
record NewBookingForm(
        String customerName,
        String pickupAddress,
        String dropoffAddress,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime pickupTime,
        long assignmentLeadTimeSeconds,
        boolean supplierRejects,
        int paymentTransientFailures,
        long activityLatencyMillis) {
}
