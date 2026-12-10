package io.temporal.workshops.booking.taxiride.worker.workflow;

import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import java.time.Duration;
import java.time.Instant;

import io.temporal.api.enums.v1.IndexedValueType;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestEnvironmentOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkflowImplementationOptions;

import io.temporal.workshops.booking.taxiride.api.BookingRequest;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.api.DemoOptions;
import io.temporal.workshops.booking.taxiride.worker.activity.BookingActivities;

/** Helpers shared by the tests that run the booking workflow against the in-memory Temporal service. */
final class BookingTestFixture {
    private static final Duration ASSIGNMENT_LEAD_TIME = Duration.ofMinutes(1);
    private static final DemoOptions NO_FAILURE_NO_LATENCY = new DemoOptions(false, 0, Duration.ZERO);

    private BookingTestFixture() {
    }

    /** Creates an in-memory Temporal service that knows the {@code BookingStatus} search attribute. */
    static TestWorkflowEnvironment newEnvironment() {
        return newEnvironment(TestEnvironmentOptions.getDefaultInstance());
    }

    /** Same, with custom options, for instance to register worker interceptors. */
    static TestWorkflowEnvironment newEnvironment(TestEnvironmentOptions options) {
        var env = TestWorkflowEnvironment.newInstance(options);
        // The in-memory service only accepts search attributes it knows, like a real namespace.
        env.registerSearchAttribute(Bookings.BOOKING_STATUS.getName(), IndexedValueType.INDEXED_VALUE_TYPE_KEYWORD);
        return env;
    }

    /** Registers the workflow with the same activity options as the worker app, with the shortest allowed backoff. */
    static void registerBookingWorkflow(Worker worker) {
        var workflowOptions = WorkflowImplementationOptions.newBuilder()
                .setDefaultActivityOptions(BookingActivityOptions.create(Duration.ofSeconds(1)))
                .build();
        worker.registerWorkflowImplementationTypes(workflowOptions, BookingWorkflowImpl.class);
    }

    /** Activities that do nothing and succeed, unless a test stubs them otherwise. */
    static BookingActivities mockActivities() {
        // Without annotations: Temporal must see the activity interface, not the annotations Mockito would copy.
        return mock(BookingActivities.class, withSettings().withoutAnnotations());
    }

    static BookingRequest requestWithPickupIn(TestWorkflowEnvironment env, Duration untilPickup) {
        // Test time, not wall-clock time: the test service clock jumps ahead when it skips time.
        var now = Instant.ofEpochMilli(env.currentTimeMillis());
        return new BookingRequest(
                "test-" + System.nanoTime(),
                "Ada Lovelace",
                "1 Main Street",
                "Central Station",
                now.plus(untilPickup),
                ASSIGNMENT_LEAD_TIME,
                NO_FAILURE_NO_LATENCY);
    }

    /** Starts the workflow without waiting for it, then returns a stub bound to it for Queries and Updates. */
    static BookingWorkflow start(WorkflowClient client, BookingRequest request) {
        var workflowId = Bookings.workflowId(request.bookingId());
        var options = WorkflowOptions.newBuilder()
                .setWorkflowId(workflowId)
                .setTaskQueue(Bookings.TASK_QUEUE)
                .build();
        var starter = client.newWorkflowStub(BookingWorkflow.class, options);
        WorkflowClient.start(starter::book, request);
        return client.newWorkflowStub(BookingWorkflow.class, workflowId);
    }

    /** Updates are validated against the current status, so a test first waits for the status it expects. */
    static void awaitStatus(BookingWorkflow booking, BookingStatus expected) {
        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(20))
                .until(() -> booking.view().status() == expected);
    }

    static BookingStatus resultOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).getResult(BookingStatus.class);
    }
}
