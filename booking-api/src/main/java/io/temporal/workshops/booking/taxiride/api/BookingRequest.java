package io.temporal.workshops.booking.taxiride.api;

import java.time.Duration;
import java.time.Instant;

/**
 * Input of {@link BookingWorkflow#book}. Temporal stores it in the workflow history, so it must stay serializable
 * with the default Jackson data converter.
 *
 * @param bookingId          business ID, also used to derive the workflow ID
 * @param customerName       name of the customer
 * @param pickupAddress      where the driver picks the customer up
 * @param dropoffAddress     where the ride ends
 * @param pickupTime         when the customer expects the driver
 * @param assignmentLeadTime how long before pickup a driver must be assigned
 * @param demo               failure injection for the demo; {@code null} means {@link DemoOptions#defaults()}
 */
public record BookingRequest(
        String bookingId,
        String customerName,
        String pickupAddress,
        String dropoffAddress,
        Instant pickupTime,
        Duration assignmentLeadTime,
        DemoOptions demo) {

    public BookingRequest {
        if (demo == null) {
            demo = DemoOptions.defaults();
        }
    }

    /** Latest time to assign a driver; past it, the workflow cancels the booking. */
    public Instant deadline() {
        return pickupTime.minus(assignmentLeadTime);
    }
}
