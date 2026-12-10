package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLED;
import static io.temporal.demos.statemachine.api.BookingStatus.COMPLETED;
import static io.temporal.demos.statemachine.api.BookingStatus.CONFIRMED;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitStatus;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockFeedbackActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.registerWorkflows;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.requestWithPickupIn;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.resultOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.temporal.client.WorkflowClient;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestEnvironmentOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.WorkerFactoryOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.worker.ActivityLoggingInterceptor;
import io.temporal.demos.statemachine.worker.activity.BookingActivities;

/**
 * Runs the booking workflow on a worker that has the activity logging interceptor, like the worker app: the bookings
 * end exactly as without it, and each activity attempt is logged with the identity of the worker that ran it.
 */
class ActivityLoggingInterceptorTest {
    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private BookingActivities activities;
    private Logger interceptorLogger;
    private final ListAppender<ILoggingEvent> logLines = new ListAppender<>();

    @BeforeEach
    void setUp() {
        var workerFactoryOptions = WorkerFactoryOptions.newBuilder()
                .setWorkerInterceptors(new ActivityLoggingInterceptor())
                .build();
        env = newEnvironment(TestEnvironmentOptions.newBuilder()
                .setWorkerFactoryOptions(workerFactoryOptions)
                .build());

        var worker = env.newWorker(Bookings.TASK_QUEUE);
        registerWorkflows(worker);
        activities = mockActivities();
        worker.registerActivitiesImplementations(activities, mockFeedbackActivities());

        env.start();
        client = env.getWorkflowClient();

        interceptorLogger = (Logger) LoggerFactory.getLogger(ActivityLoggingInterceptor.class);
        logLines.start();
        interceptorLogger.addAppender(logLines);
    }

    @AfterEach
    void tearDown() {
        interceptorLogger.detachAppender(logLines);
        env.close();
    }

    @Test
    void bookingCompletesAndEachAttemptIsLoggedWithTheWorkerIdentity() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");
        booking.pickUp();
        booking.dropOff();

        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
        verify(activities).capturePayment(any());

        var identity = client.getOptions().getIdentity();
        var paymentLines = logLines.list.stream()
                .filter(line -> "CapturePayment".equals(valueOf(line, "activity")))
                .toList();
        assertThat(paymentLines)
                .extracting(ILoggingEvent::getMessage)
                .containsExactly("Activity started", "Activity completed");
        assertThat(paymentLines).allSatisfy(line -> {
            assertThat(valueOf(line, "worker")).isEqualTo(identity);
            assertThat(valueOf(line, "attempt")).isEqualTo(1);
        });
        assertThat(valueOf(paymentLines.getLast(), "durationMs")).isNotNull();
    }

    @Test
    void retryableFailuresAreStillRetriedAndLoggedPerAttempt() {
        doThrow(ApplicationFailure.newFailure("Payment gateway unavailable", "PaymentGatewayUnavailable"))
                .doNothing()
                .when(activities).capturePayment(any());
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));

        // Skips the retry backoff instead of waiting for it in real time.
        env.sleep(Duration.ofSeconds(5));

        awaitStatus(booking, CONFIRMED);
        verify(activities, times(2)).capturePayment(any());
        var failedLine = logLines.list.stream()
                .filter(line -> line.getLevel() == Level.WARN)
                .findFirst()
                .orElseThrow();
        assertThat(failedLine.getMessage()).isEqualTo("Activity failed");
        assertThat(valueOf(failedLine, "activity")).isEqualTo("CapturePayment");
        assertThat(valueOf(failedLine, "attempt")).isEqualTo(1);
        assertThat(valueOf(failedLine, "error")).isEqualTo("Payment gateway unavailable");
    }

    @Test
    void nonRetryableFailureStillReachesTheWorkflowUnchanged() {
        doThrow(ApplicationFailure.newNonRetryableFailure("Supplier rejected the reservation", "SupplierRejected"))
                .when(activities).reserveWithSupplier(any());
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));

        // Had the interceptor swapped the exception, the workflow would see another reason or retry the supplier.
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);
        verify(activities).reserveWithSupplier(any());
        assertThat(booking.view().failureReason()).isEqualTo("Supplier rejected the reservation");
    }

    private static Object valueOf(ILoggingEvent line, String key) {
        return line.getKeyValuePairs().stream()
                .filter(pair -> pair.key.equals(key))
                .map(pair -> pair.value)
                .findFirst()
                .orElse(null);
    }
}
