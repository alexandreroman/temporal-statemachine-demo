package io.temporal.demos.statemachine.api;

import java.time.Duration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Failure injection for the live demo, carried in the request so every booking can show a different scenario.
 *
 * @param supplierRejects          the supplier refuses the reservation (non-retryable failure)
 * @param paymentTransientFailures how many payment attempts fail before one succeeds (retried by Temporal)
 * @param activityLatency          simulated duration of each activity; {@code null} means the default, and the worker
 *                                 caps it at {@link #MAX_ACTIVITY_LATENCY}
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DemoOptions(boolean supplierRejects, int paymentTransientFailures, Duration activityLatency) {
    /**
     * Longest simulated activity latency. It stays well under the activities' 10-second start-to-close timeout: an
     * activity that sleeps longer than its timeout would time out on every attempt and be retried forever.
     */
    public static final Duration MAX_ACTIVITY_LATENCY = Duration.ofSeconds(5);

    private static final Duration DEFAULT_ACTIVITY_LATENCY = Duration.ofMillis(500);

    public DemoOptions {
        if (activityLatency == null) {
            activityLatency = DEFAULT_ACTIVITY_LATENCY;
        }
    }

    /** Happy path: no injected failure, a short latency so steps are visible in the UI. */
    public static DemoOptions defaults() {
        return new DemoOptions(false, 0, DEFAULT_ACTIVITY_LATENCY);
    }
}
