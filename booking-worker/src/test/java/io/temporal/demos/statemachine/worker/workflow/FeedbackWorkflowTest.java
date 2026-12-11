package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.FeedbackState.EXPIRED;
import static io.temporal.demos.statemachine.api.FeedbackState.RATED;
import static io.temporal.demos.statemachine.api.FeedbackState.WAITING;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitFeedbackState;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockFeedbackActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.registerWorkflows;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.resultOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.startFeedback;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.summariesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import io.grpc.StatusRuntimeException;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.EventType;
import io.temporal.api.enums.v1.UpdateWorkflowExecutionLifecycleStage;
import io.temporal.api.sdk.v1.WorkflowInteractionDefinition;
import io.temporal.api.sdk.v1.WorkflowMetadata;
import io.temporal.api.update.v1.UpdateRef;
import io.temporal.api.workflowservice.v1.PollWorkflowExecutionUpdateRequest;
import io.temporal.client.UpdateOptions;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.client.WorkflowUpdateStage;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.worker.activity.FeedbackActivities;

/**
 * Runs the feedback workflow on its own, started directly rather than by a booking, against the in-memory Temporal
 * service. The service skips time while a test waits for a result, so the 2-minute feedback window closes at once.
 */
class FeedbackWorkflowTest {
    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private FeedbackActivities activities;

    @BeforeEach
    void setUp() {
        env = newEnvironment();

        var worker = env.newWorker(Bookings.TASK_QUEUE);
        registerWorkflows(worker);
        activities = mockFeedbackActivities();
        worker.registerActivitiesImplementations(mockActivities(), activities);

        env.start();
        client = env.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    @Test
    void ratingIsAcceptedAndCompletesTheWorkflow() {
        var feedback = startFeedback(client, newRequest());
        awaitFeedbackState(feedback, WAITING);

        var view = feedback.rate(5, "  Smooth ride  ");

        assertThat(view.state()).isEqualTo(RATED);
        assertThat(view.stars()).isEqualTo(5);
        assertThat(view.comment()).isEqualTo("Smooth ride");
        assertThat(view.ratedAt()).isNotNull();
        assertThat(resultOf(feedback)).isEqualTo(RATED);
        // Rated before the reminder was due: no reminder.
        verify(activities, never()).remindToRate(any());
        assertThat(feedback.view().reminderSent()).isFalse();
    }

    @Test
    void definitionDescribesTheQueryAndUpdate() {
        var feedback = startFeedback(client, newRequest());
        awaitFeedbackState(feedback, WAITING);

        var definition = WorkflowStub.fromTyped(feedback)
                .query(WorkflowClient.QUERY_TYPE_WORKFLOW_METADATA, WorkflowMetadata.class)
                .getDefinition();

        assertThat(definition.getUpdateDefinitionsList())
                .extracting(WorkflowInteractionDefinition::getName, WorkflowInteractionDefinition::getDescription)
                .containsExactly(tuple(
                        "rate", "Rate the ride from 1 to 5 stars, with an optional comment; one rating per ride"));
        assertThat(definition.getQueryDefinitionsList())
                .extracting(WorkflowInteractionDefinition::getName, WorkflowInteractionDefinition::getDescription)
                .contains(tuple("view", "Current state of the feedback request: rating, reminder and deadline"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void starsOutOfRangeAreRejected(int stars) {
        var request = newRequest();
        var feedback = startFeedback(client, request);
        awaitFeedbackState(feedback, WAITING);

        var rejection = assertThrows(WorkflowUpdateException.class, () -> feedback.rate(stars, "Out of range"));

        assertThat(rejection.getCause()).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.getOriginalMessage()).isEqualTo("Stars must be between 1 and 5"));
        assertThat(feedback.view().state()).isEqualTo(WAITING);
        // The validator rejected the Update before it was written: the history shows no trace of it.
        var history = client.fetchHistory(Bookings.feedbackWorkflowId(request.bookingId()));
        assertThat(history.getEvents())
                .noneMatch(event -> event.getEventType() == EventType.EVENT_TYPE_WORKFLOW_EXECUTION_UPDATE_ACCEPTED);
    }

    @Test
    void secondRatingIsRejected() throws Exception {
        // The workflow completes right after a rating, so a second rating usually finds it closed. Holding the
        // reminder activity keeps it open after the first rating, long enough for the validator to see RATED.
        var reminderStarted = new CountDownLatch(1);
        var releaseReminder = new CountDownLatch(1);
        doAnswer(invocation -> {
            reminderStarted.countDown();
            releaseReminder.await(10, TimeUnit.SECONDS);
            return null;
        }).when(activities).remindToRate(any());
        var feedback = startFeedback(client, newRequest());
        env.sleep(FeedbackWorkflowImpl.REMINDER_DELAY);
        assertThat(reminderStarted.await(10, TimeUnit.SECONDS)).as("reminder started").isTrue();

        assertThat(feedback.rate(4, null).state()).isEqualTo(RATED);
        var rejection = assertThrows(WorkflowUpdateException.class, () -> feedback.rate(1, "Changed my mind"));
        releaseReminder.countDown();

        assertThat(rejection.getCause()).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.getOriginalMessage()).isEqualTo(FeedbackWorkflow.RIDE_ALREADY_RATED));
        assertThat(resultOf(feedback)).isEqualTo(RATED);
        var view = feedback.view();
        assertThat(view.stars()).isEqualTo(4);
        assertThat(view.comment()).isNull();
        assertThat(view.reminderSent()).isTrue();
    }

    // Updates sent before any worker has picked up the workflow reach it together, in its very first workflow task,
    // before collect() has run. Each validator then runs once the previous handler has blocked: the first handler
    // must have recorded its rating by then, or a second rating would pass the validator too.
    @Test
    void secondRatingInTheFirstWorkflowTaskIsRejected() throws Exception {
        // A dedicated environment whose worker starts only once both Updates are admitted by the service.
        try (var heldEnv = newEnvironment()) {
            var worker = heldEnv.newWorker(Bookings.TASK_QUEUE);
            registerWorkflows(worker);
            worker.registerActivitiesImplementations(mockActivities(), mockFeedbackActivities());
            var heldClient = heldEnv.getWorkflowClient();
            var request = newRequest();
            var feedback = WorkflowStub.fromTyped(startFeedback(heldClient, request));

            // Each call blocks until its Update completes, which needs a worker: send them from other threads.
            var first = CompletableFuture.supplyAsync(() -> rate(feedback, "first-rating", 4, "Smooth ride"));
            awaitAdmitted(heldClient, request, "first-rating");
            var second = CompletableFuture.supplyAsync(() -> rate(feedback, "second-rating", 1, "Changed my mind"));
            awaitAdmitted(heldClient, request, "second-rating");
            heldEnv.start();

            assertThat(first.get(10, TimeUnit.SECONDS).stars()).isEqualTo(4);
            var rejection = assertThrows(ExecutionException.class, () -> second.get(10, TimeUnit.SECONDS));
            assertThat(rejection.getCause()).isInstanceOf(WorkflowUpdateException.class);
            assertThat(rejection.getCause().getCause()).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                    assertThat(failure.getOriginalMessage()).isEqualTo(FeedbackWorkflow.RIDE_ALREADY_RATED));
            assertThat(feedback.getResult(FeedbackState.class)).isEqualTo(RATED);
            var view = feedback.query("view", FeedbackView.class);
            assertThat(view.stars()).isEqualTo(4);
            assertThat(view.comment()).isEqualTo("Smooth ride");
            // Rated before collect() even ran: no reminder.
            assertThat(view.reminderSent()).isFalse();
        }
    }

    @Test
    void withoutARatingTheCustomerIsRemindedOnceThenTheFeedbackExpires() {
        var request = newRequest();
        var startedAt = Instant.ofEpochMilli(env.currentTimeMillis());
        var feedback = startFeedback(client, request);

        // Waiting for the result lets the test service skip time: the reminder, then the deadline.
        assertThat(resultOf(feedback)).isEqualTo(EXPIRED);

        verify(activities, times(1)).remindToRate(request);
        var view = feedback.view();
        assertThat(view.state()).isEqualTo(EXPIRED);
        assertThat(view.reminderSent()).isTrue();
        assertThat(view.stars()).isZero();
        assertThat(view.remindAt()).isAfterOrEqualTo(startedAt.plus(FeedbackWorkflowImpl.REMINDER_DELAY));
        assertThat(view.deadline()).isAfterOrEqualTo(startedAt.plus(FeedbackWorkflowImpl.FEEDBACK_WINDOW));
        var workflowId = Bookings.feedbackWorkflowId(request.bookingId());
        assertThat(summariesOf(client, workflowId, EventType.EVENT_TYPE_ACTIVITY_TASK_SCHEDULED))
                .containsExactly("Remind customer to rate the ride");
        assertThat(summariesOf(client, workflowId, EventType.EVENT_TYPE_TIMER_STARTED))
                .containsExactly("Reminder delay", "Feedback deadline");
    }

    @Test
    void ratingAfterExpiryFails() {
        var feedback = startFeedback(client, newRequest());
        assertThat(resultOf(feedback)).isEqualTo(EXPIRED);

        // The workflow is closed: the server refuses the Update itself, with NOT_FOUND, before any validator could
        // run. The client reports it as a workflow not found, not as a rejected Update.
        assertThatThrownBy(() -> feedback.rate(5, "Too late"))
                .isInstanceOf(WorkflowNotFoundException.class);
    }

    /** Sends a rate Update with a chosen ID, so the test can follow it on the service, and waits for its result. */
    private static FeedbackView rate(WorkflowStub feedback, String updateId, int stars, String comment) {
        var options = UpdateOptions.newBuilder(FeedbackView.class)
                .setUpdateName("rate")
                .setUpdateId(updateId)
                .setWaitForStage(WorkflowUpdateStage.COMPLETED)
                .build();
        return feedback.startUpdate(options, stars, comment).getResult();
    }

    /** Waits until the service knows the Update: admitted, it waits for a worker to pick up the workflow. */
    private static void awaitAdmitted(WorkflowClient client, FeedbackRequest request, String updateId) {
        var execution = WorkflowExecution.newBuilder()
                .setWorkflowId(Bookings.feedbackWorkflowId(request.bookingId()))
                .build();
        var poll = PollWorkflowExecutionUpdateRequest.newBuilder()
                .setNamespace(client.getOptions().getNamespace())
                .setUpdateRef(UpdateRef.newBuilder().setWorkflowExecution(execution).setUpdateId(updateId))
                .build();
        var admitted = UpdateWorkflowExecutionLifecycleStage.UPDATE_WORKFLOW_EXECUTION_LIFECYCLE_STAGE_ADMITTED;
        var service = client.getWorkflowServiceStubs().blockingStub();
        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(20))
                // NOT_FOUND until the Update reaches the service.
                .ignoreException(StatusRuntimeException.class)
                .until(() -> service.pollWorkflowExecutionUpdate(poll).getStage() == admitted);
    }

    private static FeedbackRequest newRequest() {
        return new FeedbackRequest("test-" + System.nanoTime(), "Ada Lovelace", "driver-7");
    }
}
