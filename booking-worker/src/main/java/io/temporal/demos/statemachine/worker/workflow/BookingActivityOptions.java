package io.temporal.demos.statemachine.worker.workflow;

import java.time.Duration;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;

/**
 * Timeouts and retry policy of the booking activities, shared by the worker and the tests.
 *
 * <p>Temporal retries a failed activity on its own, with exponential backoff, until it succeeds or throws a
 * non-retryable failure. No maximum number of attempts is set on purpose: a transient outage just delays the booking
 * rather than losing it.
 */
public final class BookingActivityOptions {
    private static final Duration START_TO_CLOSE_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration INITIAL_RETRY_INTERVAL = Duration.ofSeconds(1);
    private static final double BACKOFF_COEFFICIENT = 2.0;

    private BookingActivityOptions() {
    }

    /**
     * @param maxRetryInterval upper bound of the wait between two attempts; must not be shorter than 1 second, the
     *                         initial interval
     */
    public static ActivityOptions create(Duration maxRetryInterval) {
        var retryOptions = RetryOptions.newBuilder()
                .setInitialInterval(INITIAL_RETRY_INTERVAL)
                .setBackoffCoefficient(BACKOFF_COEFFICIENT)
                .setMaximumInterval(maxRetryInterval)
                .build();
        return ActivityOptions.newBuilder()
                // Detects a worker that crashed in the middle of an activity: the attempt is retried elsewhere. Every
                // attempt must fit in it, hence the cap on the simulated latency (DemoOptions.MAX_ACTIVITY_LATENCY).
                .setStartToCloseTimeout(START_TO_CLOSE_TIMEOUT)
                .setRetryOptions(retryOptions)
                .build();
    }
}
