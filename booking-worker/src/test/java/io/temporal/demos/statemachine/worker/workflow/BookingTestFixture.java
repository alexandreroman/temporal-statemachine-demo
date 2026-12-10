package io.temporal.demos.statemachine.worker.workflow;

import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import io.temporal.api.enums.v1.EventType;
import io.temporal.api.enums.v1.IndexedValueType;
import io.temporal.api.sdk.v1.WorkflowMetadata;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.testing.TestEnvironmentOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkflowImplementationOptions;

import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.DemoOptions;
import io.temporal.demos.statemachine.worker.activity.BookingActivities;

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

    /**
     * A Signal returns once the server has recorded it, before the workflow has handled it: a test waits until the
     * view lists the expected number of Signals.
     */
    static void awaitSignalCount(BookingWorkflow booking, int expected) {
        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(20))
                .until(() -> booking.view().signals().size() == expected);
    }

    static BookingStatus resultOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).getResult(BookingStatus.class);
    }

    /** The summaries the Temporal UI shows on the events of the given type, in history order. */
    static List<String> summariesOf(WorkflowClient client, BookingWorkflow booking, EventType eventType) {
        var workflowId = WorkflowStub.fromTyped(booking).getExecution().getWorkflowId();
        // A summary is stored in the event user metadata as a payload, encoded like any other value.
        return client.fetchHistory(workflowId).getEvents().stream()
                .filter(event -> event.getEventType() == eventType)
                .map(event -> DefaultDataConverter.STANDARD_INSTANCE
                        .fromPayload(event.getUserMetadata().getSummary(), String.class, String.class))
                .toList();
    }

    /** What the Temporal UI reads about a running workflow, through the {@code __temporal_workflow_metadata} Query. */
    static WorkflowMetadata metadataOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking)
                .query(WorkflowClient.QUERY_TYPE_WORKFLOW_METADATA, WorkflowMetadata.class);
    }

    /** The current details the Temporal UI shows on the workflow page. */
    static String currentDetailsOf(BookingWorkflow booking) {
        return metadataOf(booking).getCurrentDetails();
    }
}
