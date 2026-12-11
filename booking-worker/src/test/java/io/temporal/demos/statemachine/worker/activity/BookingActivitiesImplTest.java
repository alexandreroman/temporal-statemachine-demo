package io.temporal.demos.statemachine.worker.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;

import io.temporal.api.enums.v1.EventType;
import io.temporal.client.WorkflowOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestActivityEnvironment;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.workflow.Workflow;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.DemoOptions;
import io.temporal.demos.statemachine.worker.workflow.BookingActivityOptions;

/**
 * The failure injection of the fake activities, tested outside any booking. {@link TestActivityEnvironment} runs an
 * activity once, as a single attempt numbered 0, so the payment test, which depends on the attempt number, runs the
 * activity from a tiny workflow instead: the in-memory service then retries it for real.
 */
class BookingActivitiesImplTest {
    private static final Duration NO_LATENCY = Duration.ZERO;
    private static final Duration MAX_RETRY = Duration.ofSeconds(1);

    private TestActivityEnvironment activityEnv;
    private BookingActivities activities;

    @BeforeEach
    void setUp() {
        activityEnv = TestActivityEnvironment.newInstance();
        activityEnv.registerActivitiesImplementations(new BookingActivitiesImpl());
        activities = activityEnv.newActivityStub(BookingActivities.class, BookingActivityOptions.create(MAX_RETRY));
    }

    @AfterEach
    void tearDown() {
        activityEnv.close();
    }

    @Test
    void supplierRejectionIsANonRetryableFailure() {
        var request = requestWith(new DemoOptions(true, 0, NO_LATENCY));

        var failure = assertThrows(ActivityFailure.class, () -> activities.reserveWithSupplier(request));

        // Non-retryable: Temporal gives up at once, and the workflow compensates instead of waiting for a retry.
        assertThat(failure.getCause()).isInstanceOfSatisfying(ApplicationFailure.class, cause -> {
            assertThat(cause.isNonRetryable()).isTrue();
            assertThat(cause.getType()).isEqualTo("SupplierRejected");
        });
    }

    @Test
    void supplierAcceptsWithoutInjectedRejection() {
        var request = requestWith(new DemoOptions(false, 0, NO_LATENCY));

        assertDoesNotThrow(() -> activities.reserveWithSupplier(request));
    }

    @Test
    void paymentFailsWhileTheAttemptIsWithinTheInjectedFailuresThenSucceeds() {
        try (var env = TestWorkflowEnvironment.newInstance()) {
            var worker = env.newWorker(PaymentWorkflow.TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(PaymentWorkflowImpl.class);
            worker.registerActivitiesImplementations(new BookingActivitiesImpl());
            env.start();
            var options = WorkflowOptions.newBuilder()
                    .setWorkflowId("payment-" + System.nanoTime())
                    .setTaskQueue(PaymentWorkflow.TASK_QUEUE)
                    .build();
            var workflow = env.getWorkflowClient().newWorkflowStub(PaymentWorkflow.class, options);

            // Waiting for the result lets the in-memory service skip the retry backoff.
            workflow.capturePayment(requestWith(new DemoOptions(false, 2, NO_LATENCY)));

            // The history records the successful attempt only: the third, once both injected failures were retried.
            var startedAttempts = env.getWorkflowClient().fetchHistory(options.getWorkflowId()).getEvents().stream()
                    .filter(event -> event.getEventType() == EventType.EVENT_TYPE_ACTIVITY_TASK_STARTED)
                    .map(event -> event.getActivityTaskStartedEventAttributes().getAttempt())
                    .toList();
            assertThat(startedAttempts).containsExactly(3);
        }
    }

    @Test
    void latencyIsCappedWellUnderTheActivityTimeout() {
        var tooLong = new DemoOptions(false, 0, Duration.ofMinutes(1));
        var reasonable = new DemoOptions(false, 0, Duration.ofMillis(800));

        assertThat(BookingActivitiesImpl.cappedLatency(tooLong)).isEqualTo(DemoOptions.MAX_ACTIVITY_LATENCY);
        assertThat(BookingActivitiesImpl.cappedLatency(reasonable)).isEqualTo(Duration.ofMillis(800));
    }

    // At the cap, every attempt would time out and be retried forever if it did not fit in the start-to-close timeout.
    @Test
    void latencyCapFitsInTheStartToCloseTimeout() {
        var startToCloseTimeout = BookingActivityOptions.create(MAX_RETRY).getStartToCloseTimeout();

        assertThat(DemoOptions.MAX_ACTIVITY_LATENCY).isLessThan(startToCloseTimeout);
    }

    private static BookingRequest requestWith(DemoOptions demo) {
        var pickupTime = Instant.parse("2026-01-15T10:00:00Z");
        return new BookingRequest(
                "test-" + System.nanoTime(),
                "Ada Lovelace",
                "1 Main Street",
                "Central Station",
                pickupTime,
                Duration.ofMinutes(1),
                demo);
    }

    /** Calls the payment activity alone, with the booking's retry policy. */
    @WorkflowInterface
    public interface PaymentWorkflow {
        String TASK_QUEUE = "booking-activities-test";

        @WorkflowMethod
        void capturePayment(BookingRequest request);
    }

    public static class PaymentWorkflowImpl implements PaymentWorkflow {
        private final BookingActivities activities = Workflow.newActivityStub(
                BookingActivities.class, BookingActivityOptions.create(MAX_RETRY));

        @Override
        public void capturePayment(BookingRequest request) {
            activities.capturePayment(request);
        }
    }
}
