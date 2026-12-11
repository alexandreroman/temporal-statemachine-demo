package io.temporal.demos.statemachine.worker;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.spi.FilterReply;
import io.temporal.failure.ApplicationFailure;
import io.temporal.failure.CanceledFailure;
import org.junit.jupiter.api.Test;

/**
 * The filter drops a single SDK warning: a {@link CanceledFailure} reported by the SDK's deterministic runner. Every
 * other log call goes on to the logger levels and appenders as usual.
 */
class CancelledTimerWarningFilterTest {
    private static final String DETERMINISTIC_RUNNER = "io.temporal.internal.sync.DeterministicRunnerImpl";
    private static final String SDK_MESSAGE =
            "Promise completed with exception and was never accessed. The ignored exception:";

    private final LoggerContext loggerContext = new LoggerContext();
    private final CancelledTimerWarningFilter filter = new CancelledTimerWarningFilter();

    @Test
    void deniesACancelledTimerReportedByTheDeterministicRunner() {
        var reply = decide(DETERMINISTIC_RUNNER, new CanceledFailure("Canceled by request"));

        assertThat(reply).isEqualTo(FilterReply.DENY);
    }

    @Test
    void letsAnotherExceptionFromTheDeterministicRunnerThrough() {
        var reply = decide(DETERMINISTIC_RUNNER, ApplicationFailure.newFailure("Payment declined", "PaymentDeclined"));

        assertThat(reply).isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void letsACancellationFromAnotherLoggerThrough() {
        var reply = decide(ActivityLoggingInterceptor.class.getName(), new CanceledFailure("Canceled by request"));

        assertThat(reply).isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void letsALogCallWithoutExceptionThrough() {
        var reply = decide(DETERMINISTIC_RUNNER, null);

        assertThat(reply).isEqualTo(FilterReply.NEUTRAL);
    }

    private FilterReply decide(String loggerName, Throwable exception) {
        var logger = loggerContext.getLogger(loggerName);
        return filter.decide(null, logger, Level.WARN, SDK_MESSAGE, null, exception);
    }
}
