package io.temporal.workshops.booking.taxiride.frontend;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Frontend settings ({@code booking.frontend.*}).
 *
 * @param temporalUiBaseUrl base URL of the Temporal UI, used for the "Open in Temporal UI" links
 * @param stuckAfter        a booking still {@code CONFIRMED} after this long is listed by the "Stuck" filter
 * @param listLimit         maximum number of bookings shown in the list
 */
@ConfigurationProperties("booking.frontend")
record FrontendProperties(
        @DefaultValue("http://localhost:8233") String temporalUiBaseUrl,
        @DefaultValue("2m") Duration stuckAfter,
        @DefaultValue("50") int listLimit) {
}
