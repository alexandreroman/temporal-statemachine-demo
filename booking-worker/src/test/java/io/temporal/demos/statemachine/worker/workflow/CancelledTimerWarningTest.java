package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.BookingStatus.CONFIRMED;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitStatus;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockFeedbackActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.registerWorkflows;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.requestWithPickupIn;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;
import io.temporal.failure.CanceledFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.worker.CancelledTimerWarningFilter;

/**
 * Runs a real booking on a real worker cache to check that the SDK warning about a cancelled timer, see
 * {@link CancelledTimerWarningFilter}, never reaches the logs.
 *
 * <p>If this test times out waiting for the SDK to report the cancelled timer, the SDK no longer reports it: the
 * filter, this test and {@code logback-spring.xml} can go.
 */
class CancelledTimerWarningTest {
    private static final String DETERMINISTIC_RUNNER = "io.temporal.internal.sync.DeterministicRunnerImpl";

    private TestWorkflowEnvironment env;
    private LoggerContext loggerContext;
    private Logger runnerLogger;
    // Placed before the filter under test, it sees the SDK's log call even when the filter then drops it.
    private final SdkReports sdkReports = new SdkReports();
    private final CancelledTimerWarningFilter filter = new CancelledTimerWarningFilter();
    private final ListAppender<ILoggingEvent> logLines = new ListAppender<>();

    @BeforeEach
    void setUp() {
        env = newEnvironment();
        var worker = env.newWorker(Bookings.TASK_QUEUE);
        registerWorkflows(worker);
        worker.registerActivitiesImplementations(mockActivities(), mockFeedbackActivities());
        env.start();

        // The tests run without Spring, so logback-spring.xml is not loaded: register the filter like it does.
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        loggerContext.addTurboFilter(sdkReports);
        loggerContext.addTurboFilter(filter);
        runnerLogger = loggerContext.getLogger(DETERMINISTIC_RUNNER);
        logLines.start();
        runnerLogger.addAppender(logLines);
    }

    @AfterEach
    void tearDown() {
        runnerLogger.detachAppender(logLines);
        loggerContext.getTurboFilterList().remove(filter);
        loggerContext.getTurboFilterList().remove(sdkReports);
        env.close();
    }

    @Test
    void theSdkWarningAboutTheCancelledDeadlineTimerNeverReachesTheLogs() {
        var booking = start(env.getWorkflowClient(), requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        // The driver comes before the assignment deadline: the SDK cancels the deadline timer of Workflow.await.
        booking.driverAssigned("driver-7");

        // Stopping the worker drops its cache, which closes the cached booking: the SDK reports the cancelled timer.
        env.getWorkerFactory().shutdownNow();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(sdkReports.exceptions).hasAtLeastOneElementOfType(CanceledFailure.class));
        assertThat(logLines.list).isEmpty();
    }

    /** Records the exceptions the deterministic runner logs, and lets every log call go on. */
    private static final class SdkReports extends TurboFilter {
        // The SDK logs from its own shutdown thread while the test thread reads.
        private final List<Throwable> exceptions = new CopyOnWriteArrayList<>();

        @Override
        public FilterReply decide(
                Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
            if (t != null && DETERMINISTIC_RUNNER.equals(logger.getName())) {
                exceptions.add(t);
            }
            return FilterReply.NEUTRAL;
        }
    }
}
