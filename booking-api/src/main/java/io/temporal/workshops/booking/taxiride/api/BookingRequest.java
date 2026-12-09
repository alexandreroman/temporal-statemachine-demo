package io.temporal.workshops.booking.taxiride.api;

import java.time.Duration;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Input of {@link BookingWorkflow#book}. Temporal stores it in the workflow history, so it must stay serializable
 * with the default Jackson data converter.
 *
 * <p>The payload records of this package share two Jackson annotations. Temporal keeps payloads in workflow
 * histories and passes them between workers and clients that may run different versions of this contract:
 * {@code ignoreUnknown} lets an older reader accept a payload carrying a field added by a newer version, and
 * {@code NON_DEFAULT} leaves out {@code null}, {@code false}, {@code 0} and empty values, which keeps histories small.
 * A reader therefore treats a missing field as its default.
 *
 * @param bookingId          business ID, also used to derive the workflow ID
 * @param customerName       name of the customer
 * @param pickupAddress      where the driver picks the customer up
 * @param dropoffAddress     where the ride ends
 * @param pickupTime         when the customer expects the driver
 * @param assignmentLeadTime how long before pickup a driver must be assigned
 * @param demo               failure injection for the demo; {@code null} means {@link DemoOptions#defaults()}
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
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
