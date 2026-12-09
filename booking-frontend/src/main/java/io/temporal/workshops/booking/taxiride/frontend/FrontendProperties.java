package io.temporal.workshops.booking.taxiride.frontend;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Frontend settings ({@code booking.frontend.*}). Their values live in {@code application.yaml} only, where workshop
 * readers can see and change them.
 *
 * @param temporalUiBaseUrl base URL of the Temporal UI, used for the "Open in Temporal UI" links
 * @param stuckAfter        a booking still {@code CONFIRMED} after this long is listed by the "Stuck" filter
 * @param listLimit         maximum number of bookings shown in the list
 */
@ConfigurationProperties("booking.frontend")
public record FrontendProperties(
        String temporalUiBaseUrl,
        Duration stuckAfter,
        int listLimit) {
}
