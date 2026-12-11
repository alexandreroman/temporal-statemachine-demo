package io.temporal.demos.statemachine.frontend;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Frontend settings ({@code booking.frontend.*}). Defaults live in {@code application.yaml}, where demo readers can
 * see and change them; this record declares none. A profile file may override them, as {@code application-cloud.yaml}
 * does for the Temporal UI link.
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
