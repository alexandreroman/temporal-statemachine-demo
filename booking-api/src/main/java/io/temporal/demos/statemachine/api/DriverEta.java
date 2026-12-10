package io.temporal.demos.statemachine.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Latest estimate of how far away the assigned driver is, as reported by the {@link BookingWorkflow#driverEta(int)}
 * Signal.
 *
 * <p>A record rather than a plain {@code Integer} in the view: with {@code NON_DEFAULT}, an ETA of 0 minutes would be
 * left out of the payload and read back as "no ETA". Here the record itself is present or absent, and 0 survives.
 *
 * @param minutes    how many minutes away the driver is, 0 when arriving
 * @param reportedAt when the Signal was handled, in workflow time
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DriverEta(int minutes, Instant reportedAt) {
}
