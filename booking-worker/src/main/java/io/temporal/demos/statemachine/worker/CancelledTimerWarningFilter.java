package io.temporal.demos.statemachine.worker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import io.temporal.failure.CanceledFailure;
import org.slf4j.Marker;

/**
 * Drops the SDK warning "Promise completed with exception and was never accessed" when the ignored exception is a
 * {@link CanceledFailure}: in this demo, that failure comes from a timer the SDK cancelled on purpose, so nothing went
 * wrong.
 *
 * <p>{@code Workflow.await(timeout, ...)} races a durable timer against a condition: the driver assignment deadline in
 * {@code BookingWorkflowImpl}, the reminder and the deadline in {@code FeedbackWorkflowImpl}. When the condition wins
 * (a driver is assigned, a rating arrives), the SDK cancels the timer. The cancelled timer fails a Promise internal to
 * the SDK, which the SDK never reads. When the worker later drops the workflow from its cache (worker shutdown or
 * restart, cache eviction), it reports every unread failed Promise with a WARN and a stack trace. Known SDK issue,
 * <a href="https://github.com/temporalio/sdk-java/issues/631">temporalio/sdk-java#631</a>: remove this filter once
 * the SDK reads its own Promise.
 *
 * <p>Only a {@link CanceledFailure} reported by that SDK class is dropped, whatever the cancelled Promise stood for: a
 * timer, but also an activity or a child workflow. An unread Promise that failed with any other exception, in the SDK
 * or in our workflow code, still gets reported. A {@link CanceledFailure} only reports a cancellation someone asked
 * for, workflow code or a client cancelling the workflow, never a fault, so dropping it hides no error.
 *
 * <p>A Logback turbo filter sees each log call before any logger level or appender. It is declared in
 * {@code logback-spring.xml}, which Spring Boot reloads every time it initializes logging, devtools restarts included.
 * Logback creates it by reflection: the class and its implicit constructor must stay public.
 */
public class CancelledTimerWarningFilter extends TurboFilter {
    // DeterministicRunnerImpl is package-private in the SDK: its logger name is the only handle on it.
    private static final String DETERMINISTIC_RUNNER_LOGGER = "io.temporal.internal.sync.DeterministicRunnerImpl";

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        if (t instanceof CanceledFailure && DETERMINISTIC_RUNNER_LOGGER.equals(logger.getName())) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }
}
