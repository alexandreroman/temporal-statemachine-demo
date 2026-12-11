package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLED;
import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLING;
import static io.temporal.demos.statemachine.api.BookingStatus.COMPLETED;
import static io.temporal.demos.statemachine.api.BookingStatus.CONFIRMED;
import static io.temporal.demos.statemachine.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.demos.statemachine.api.BookingStatus.PICKED_UP;
import static io.temporal.demos.statemachine.api.BookingStatus.REQUESTED;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitFeedbackState;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitSignalCount;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitStatus;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.currentDetailsOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.metadataOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockFeedbackActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.registerWorkflows;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.requestWithPickupIn;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.resultOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.start;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.startFeedback;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.summariesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.temporal.api.enums.v1.EventType;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.sdk.v1.WorkflowInteractionDefinition;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.client.WorkflowUpdateHandle;
import io.temporal.client.WorkflowUpdateStage;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.api.ReceivedSignal;
import io.temporal.demos.statemachine.api.Transition;
import io.temporal.demos.statemachine.worker.activity.BookingActivities;
import io.temporal.demos.statemachine.worker.activity.FeedbackActivities;

/**
 * Runs the real workflow against an in-memory Temporal service with mocked activities. The service skips time while
 * the test waits for a result, so a 10-minute timer fires in milliseconds: no running server, no real waiting.
 */
class BookingWorkflowTest {
    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private BookingActivities activities;
    private FeedbackActivities feedbackActivities;

    @BeforeEach
    void setUp() {
        env = newEnvironment();

        var worker = env.newWorker(Bookings.TASK_QUEUE);
        registerWorkflows(worker);
        activities = mockActivities();
        feedbackActivities = mockFeedbackActivities();
        worker.registerActivitiesImplementations(activities, feedbackActivities);

        env.start();
        client = env.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    @Test
    void happyPathCompletesTheRide() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);

        assertThat(booking.driverAssigned("driver-7")).isEqualTo(DRIVER_ASSIGNED);
        assertThat(booking.pickUp()).isEqualTo(PICKED_UP);
        assertThat(booking.dropOff()).isEqualTo(COMPLETED);

        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
        var view = booking.view();
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, DRIVER_ASSIGNED, PICKED_UP, COMPLETED);
        assertThat(view.driverId()).isEqualTo("driver-7");
        assertThat(view.compensations()).isEmpty();
        assertThat(view.availableActions()).isEmpty();
        assertThat(view.stateMachine()).isEqualTo(BookingTransitions.allTransitions());
        assertThat(searchableStatusOf(booking)).isEqualTo("COMPLETED");
        assertThat(summariesOf(client, booking, EventType.EVENT_TYPE_ACTIVITY_TASK_SCHEDULED)).containsExactly(
                "Reserve taxi with supplier",
                "Capture payment",
                "Notify customer: booking confirmed",
                "Notify customer: ride completed");
        assertThat(summariesOf(client, booking, EventType.EVENT_TYPE_TIMER_STARTED))
                .containsExactly("Driver assignment deadline");
    }

    @Test
    void completedBookingStartsAFeedbackChildThatOutlivesIt() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");
        booking.pickUp();
        booking.dropOff();

        assertThat(resultOf(booking)).isEqualTo(COMPLETED);

        // The booking has completed; its child, abandoned on purpose, is still running and waiting for the rating.
        var feedbackWorkflowId = Bookings.feedbackWorkflowId(request.bookingId());
        assertThat(feedbackWorkflowId).isEqualTo("booking-" + request.bookingId() + "-feedback");
        assertThat(booking.view().feedbackWorkflowId()).isEqualTo(feedbackWorkflowId);
        var feedback = client.newWorkflowStub(FeedbackWorkflow.class, feedbackWorkflowId);
        var description = WorkflowStub.fromTyped(feedback).describe();
        assertThat(description.getStatus()).isEqualTo(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING);
        assertThat(description.getParentExecution().getWorkflowId())
                .isEqualTo(Bookings.workflowId(request.bookingId()));
        assertThat(description.getStaticSummary()).isEqualTo("Collect the customer's rating");
        var feedbackView = feedback.view();
        assertThat(feedbackView.state()).isEqualTo(FeedbackState.WAITING);
        assertThat(feedbackView.request())
                .isEqualTo(new FeedbackRequest(request.bookingId(), request.customerName(), "driver-7"));
        assertThat(currentDetailsOf(booking))
                .isEqualTo("**Status:** COMPLETED\n\nRide completed. The child workflow `" + feedbackWorkflowId
                        + "` collects the customer's rating and keeps running after this booking closes.");

        // The child goes on without its parent: it can still be rated.
        assertThat(feedback.rate(5, "Great driver").state()).isEqualTo(FeedbackState.RATED);
        assertThat(WorkflowStub.fromTyped(feedback).getResult(FeedbackState.class)).isEqualTo(FeedbackState.RATED);
    }

    // The feedback is an optional follow-up: a child that cannot start (here, a workflow already runs with its ID)
    // must not fail a ride that is done.
    @Test
    void bookingCompletesWhenItsFeedbackChildCannotStart() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var startedByHand = startFeedback(client, new FeedbackRequest(request.bookingId(), "Someone else", "driver-1"));
        awaitFeedbackState(startedByHand, FeedbackState.WAITING);
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");
        booking.pickUp();
        booking.dropOff();

        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
        assertThat(booking.view().feedbackWorkflowId()).isNull();
        assertThat(currentDetailsOf(booking)).isEqualTo("**Status:** COMPLETED\n\nRide completed.");
        // The workflow that held the ID is left alone.
        assertThat(startedByHand.view().request().customerName()).isEqualTo("Someone else");
    }

    @Test
    void cancelledBookingStartsNoFeedbackChild() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);

        assertThat(booking.cancel("Customer changed plans")).isEqualTo(CANCELLED);
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);

        assertThat(booking.view().feedbackWorkflowId()).isNull();
        var feedback = client.newUntypedWorkflowStub(Bookings.feedbackWorkflowId(request.bookingId()));
        assertThrows(WorkflowNotFoundException.class, feedback::describe);
        verify(feedbackActivities, never()).remindToRate(any());
    }

    @Test
    void currentDetailsDescribeWhatTheBookingWaitsFor() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);

        assertThat(currentDetailsOf(booking))
                .startsWith("**Status:** CONFIRMED")
                .contains("Waiting for a driver until " + request.deadline().truncatedTo(ChronoUnit.SECONDS));

        booking.driverAssigned("driver-7");

        assertThat(currentDetailsOf(booking))
                .startsWith("**Status:** DRIVER_ASSIGNED")
                .contains("Driver driver-7 is on the way");
    }

    @Test
    void definitionDescribesTheQueryUpdatesAndSignal() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);

        var definition = metadataOf(booking).getDefinition();

        assertThat(definition.getUpdateDefinitionsList())
                .extracting(WorkflowInteractionDefinition::getName, WorkflowInteractionDefinition::getDescription)
                .containsExactlyInAnyOrder(
                        tuple("driverAssigned", "Assign a driver to a confirmed booking"),
                        tuple("pickUp", "Mark the customer as picked up by the driver"),
                        tuple("dropOff", "Mark the ride as completed at the drop-off"),
                        tuple("cancel", "Cancel the booking before pick-up and undo the steps already done"));
        // The SDK's built-in Queries, such as __stack_trace, are listed too.
        assertThat(definition.getQueryDefinitionsList())
                .extracting(WorkflowInteractionDefinition::getName, WorkflowInteractionDefinition::getDescription)
                .contains(tuple("view", "Current state of the booking, its timeline and the actions allowed now"));
        assertThat(definition.getSignalDefinitionsList())
                .extracting(WorkflowInteractionDefinition::getName, WorkflowInteractionDefinition::getDescription)
                .containsExactly(
                        tuple("driverEta", "Driver app reports how many minutes away the driver is; last value wins"));
    }

    @Test
    void driverEtaWhileDriverAssignedIsAppliedAndTheLastValueWins() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");

        booking.driverEta(5);
        awaitSignalCount(booking, 1);

        var view = booking.view();
        var signal = view.signals().getFirst();
        // Handled after the three transitions REQUESTED, CONFIRMED and DRIVER_ASSIGNED.
        assertThat(signal)
                .isEqualTo(new ReceivedSignal("driverEta", signal.at(), "5", true, "Driver 5 min away", 3));
        assertThat(view.driverEta().minutes()).isEqualTo(5);
        assertThat(view.driverEta().reportedAt()).isEqualTo(signal.at());
        assertThat(view.status()).isEqualTo(DRIVER_ASSIGNED);
        // A Signal reports a fact: the state machine timeline is unchanged.
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, DRIVER_ASSIGNED);
        assertThat(currentDetailsOf(booking))
                .startsWith("**Status:** DRIVER_ASSIGNED")
                .contains("Driver driver-7 is on the way, about 5 min away (reported at "
                        + signal.at().truncatedTo(ChronoUnit.SECONDS) + ")");

        booking.driverEta(0);
        awaitSignalCount(booking, 2);

        assertThat(booking.view().driverEta().minutes()).isZero();
        assertThat(currentDetailsOf(booking)).contains("about 0 min away");
    }

    @Test
    void driverEtaWithoutADriverOnTheWayIsIgnoredButRecorded() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);

        booking.driverEta(5);
        awaitSignalCount(booking, 1);

        var confirmedView = booking.view();
        assertThat(confirmedView.signals().getFirst())
                .extracting(ReceivedSignal::applied, ReceivedSignal::note)
                .containsExactly(false, "Ignored: booking is CONFIRMED");
        assertThat(confirmedView.driverEta()).isNull();
        assertThat(confirmedView.status()).isEqualTo(CONFIRMED);

        booking.driverAssigned("driver-7");
        booking.pickUp();
        booking.driverEta(2);
        awaitSignalCount(booking, 2);

        var pickedUpView = booking.view();
        assertThat(pickedUpView.signals().getLast())
                .extracting(ReceivedSignal::argument, ReceivedSignal::applied, ReceivedSignal::note)
                .containsExactly("2", false, "Ignored: booking is PICKED_UP");
        assertThat(pickedUpView.driverEta()).isNull();
        assertThat(pickedUpView.status()).isEqualTo(PICKED_UP);
        // Ignoring a Signal does not disturb the workflow: the ride goes on to the end.
        assertThat(booking.dropOff()).isEqualTo(COMPLETED);
        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
        // Unlike an Update its validator rejects, an ignored Signal is in the history all the same.
        var history = client.fetchHistory(Bookings.workflowId(request.bookingId()));
        assertThat(history.getEvents())
                .filteredOn(event -> event.getEventType() == EventType.EVENT_TYPE_WORKFLOW_EXECUTION_SIGNALED)
                .hasSize(2);
    }

    @Test
    void driverEtaSentWithTheStartIsIgnoredWithoutFailingTheWorkflow() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var workflowId = Bookings.workflowId(request.bookingId());
        var options = WorkflowOptions.newBuilder()
                .setWorkflowId(workflowId)
                .setTaskQueue(Bookings.TASK_QUEUE)
                .build();
        var starter = client.newWorkflowStub(BookingWorkflow.class, options);

        // Signal-With-Start: one call starts the workflow and delivers the Signal, in the same first workflow task.
        var signalWithStart = client.newSignalWithStartRequest();
        signalWithStart.add(starter::book, request);
        signalWithStart.add(starter::driverEta, 5);
        client.signalWithStart(signalWithStart);

        var booking = client.newWorkflowStub(BookingWorkflow.class, workflowId);
        awaitStatus(booking, CONFIRMED);

        // The SDK runs the signal handler before the main method has recorded REQUESTED: no status yet.
        assertThat(booking.view().signals())
                .singleElement()
                .extracting(ReceivedSignal::applied, ReceivedSignal::note, ReceivedSignal::afterTransitions)
                .containsExactly(false, "Ignored: booking not started yet", 0);
        // The handler ignored the Signal instead of throwing: no workflow task failed.
        var history = client.fetchHistory(workflowId);
        assertThat(history.getEvents())
                .noneMatch(event -> event.getEventType() == EventType.EVENT_TYPE_WORKFLOW_TASK_FAILED);
    }

    @Test
    void negativeDriverEtaIsIgnoredButRecorded() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");

        booking.driverEta(-3);
        awaitSignalCount(booking, 1);

        var view = booking.view();
        assertThat(view.signals().getFirst())
                .extracting(ReceivedSignal::argument, ReceivedSignal::applied, ReceivedSignal::note)
                .containsExactly("-3", false, "Ignored: minutes must be 0 or more");
        assertThat(view.driverEta()).isNull();
        assertThat(view.status()).isEqualTo(DRIVER_ASSIGNED);
        assertThat(currentDetailsOf(booking)).contains("Driver driver-7 is on the way. Waiting for the pick-up.");
    }

    @Test
    void pickUpBeforeDriverAssignedIsRejected() {
        var request = requestWithPickupIn(env, Duration.ofHours(1));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);

        var rejection = assertThrows(WorkflowUpdateException.class, booking::pickUp);

        assertThat(rejection.getCause()).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
                assertThat(failure.getOriginalMessage())
                        .isEqualTo("Cannot pick up: booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL."));
        assertThat(booking.view().status()).isEqualTo(CONFIRMED);
        // The validator rejected the Update before it was written: the history shows no trace of it.
        var history = client.fetchHistory(Bookings.workflowId(request.bookingId()));
        assertThat(history.getEvents())
                .noneMatch(event -> event.getEventType() == EventType.EVENT_TYPE_WORKFLOW_EXECUTION_UPDATE_ACCEPTED);
    }

    @Test
    void cancelWhileConfirmedRefundsThenCancelsWithSupplier() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);

        // The Update returns only once the compensations are done.
        assertThat(booking.cancel("Customer changed plans")).isEqualTo(CANCELLED);

        var compensationOrder = inOrder(activities);
        compensationOrder.verify(activities).refundPayment(any());
        compensationOrder.verify(activities).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.compensations()).containsExactly("refundPayment", "cancelWithSupplier");
        assertThat(view.failureReason()).isEqualTo("Customer changed plans");
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, CANCELLING, CANCELLED);
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);
    }

    @Test
    void cancelWhileDriverAssignedRefundsThenCancelsWithSupplier() {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");

        assertThat(booking.cancel("Driver stuck in traffic")).isEqualTo(CANCELLED);

        var compensationOrder = inOrder(activities);
        compensationOrder.verify(activities).refundPayment(any());
        compensationOrder.verify(activities).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.compensations()).containsExactly("refundPayment", "cancelWithSupplier");
        assertThat(view.failureReason()).isEqualTo("Driver stuck in traffic");
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, DRIVER_ASSIGNED, CANCELLING, CANCELLED);
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);
    }

    @Test
    void cancelDuringTheReservationSkipsThePaymentAndOnlyCancelsWithSupplier() throws Exception {
        var request = requestWithPickupIn(env, Duration.ofHours(1));

        // The reservation succeeds; the cancel Update accepted meanwhile is honoured before the payment step.
        var cancel = cancelDuringReservation(request, () -> { });

        // The Update returns only once the main method has undone the reservation.
        assertThat(cancel.getResult()).isEqualTo(CANCELLED);
        var booking = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(request.bookingId()));
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);
        verify(activities, never()).capturePayment(any());
        verify(activities, never()).refundPayment(any());
        verify(activities, times(1)).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.compensations()).containsExactly("cancelWithSupplier");
        assertThat(view.failureReason()).isEqualTo("Customer changed plans");
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CANCELLING, CANCELLED);
    }

    @Test
    void reservationFailingAfterACancelKeepsTheCancelReason() throws Exception {
        var request = requestWithPickupIn(env, Duration.ofHours(1));

        var cancel = cancelDuringReservation(request, () -> {
            throw ApplicationFailure.newNonRetryableFailure("Supplier rejected the reservation", "SupplierRejected");
        });

        assertThat(cancel.getResult()).isEqualTo(CANCELLED);
        var booking = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(request.bookingId()));
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);
        // Nothing was reserved, so nothing is undone; the booking reports why it was cancelled, not the late failure.
        verify(activities, never()).capturePayment(any());
        verify(activities, never()).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.compensations()).isEmpty();
        assertThat(view.failureReason()).isEqualTo("Customer changed plans");
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CANCELLING, CANCELLED);
    }

    @Test
    void deadlineAlreadyPastWhenConfirmedCancelsTheBooking() {
        // Pickup in 30 seconds with a 1-minute assignment lead time: the driver deadline was 30 seconds ago.
        var request = requestWithPickupIn(env, Duration.ofSeconds(30));
        var booking = start(client, request);

        assertThat(resultOf(booking)).isEqualTo(CANCELLED);

        var compensationOrder = inOrder(activities);
        compensationOrder.verify(activities).refundPayment(any());
        compensationOrder.verify(activities).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.failureReason()).isEqualTo("No driver assigned before the deadline");
        assertThat(view.compensations()).containsExactly("refundPayment", "cancelWithSupplier");
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, CANCELLING, CANCELLED);
    }

    @Test
    void noDriverBeforeTheDeadlineCancelsTheBooking() {
        var request = requestWithPickupIn(env, Duration.ofMinutes(10));
        var booking = start(client, request);

        // Waiting for the result lets the test service skip time: the deadline timer fires at once.
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);

        var view = booking.view();
        assertThat(view.failureReason()).isEqualTo("No driver assigned before the deadline");
        assertThat(view.compensations()).containsExactly("refundPayment", "cancelWithSupplier");
        var cancellation = view.timeline().get(2);
        assertThat(cancellation.to()).isEqualTo(CANCELLING);
        assertThat(cancellation.at()).isAfterOrEqualTo(request.deadline());
        assertThat(summariesOf(client, booking, EventType.EVENT_TYPE_ACTIVITY_TASK_SCHEDULED)).containsExactly(
                "Reserve taxi with supplier",
                "Capture payment",
                "Notify customer: booking confirmed",
                "Refund payment (compensation)",
                "Cancel with supplier (compensation)",
                "Notify customer: booking cancelled");
        assertThat(currentDetailsOf(booking))
                .isEqualTo("**Status:** CANCELLED\n\nBooking cancelled: No driver assigned before the deadline");
    }

    @Test
    void paymentFailingTwiceIsRetriedUntilConfirmed() {
        doThrow(paymentGatewayUnavailable(1), paymentGatewayUnavailable(2))
                .doNothing()
                .when(activities).capturePayment(any());
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));

        // Skips the retry backoff (1s, then 1s) instead of waiting for it in real time.
        env.sleep(Duration.ofSeconds(5));

        awaitStatus(booking, CONFIRMED);
        verify(activities, times(3)).capturePayment(any());
        assertThat(booking.view().compensations()).isEmpty();
    }

    @Test
    void supplierRejectionCancelsWithoutCompensation() {
        doThrow(ApplicationFailure.newNonRetryableFailure("Supplier rejected the reservation", "SupplierRejected"))
                .when(activities).reserveWithSupplier(any());
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));

        assertThat(resultOf(booking)).isEqualTo(CANCELLED);

        verify(activities, never()).capturePayment(any());
        verify(activities, never()).refundPayment(any());
        verify(activities, never()).cancelWithSupplier(any());
        var view = booking.view();
        assertThat(view.failureReason()).isEqualTo("Supplier rejected the reservation");
        assertThat(view.compensations()).isEmpty();
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CANCELLING, CANCELLED);
    }

    @Test
    void driverAssignedJustBeforeTheDeadlineKeepsTheBooking() {
        var request = requestWithPickupIn(env, Duration.ofMinutes(10));
        var booking = start(client, request);
        awaitStatus(booking, CONFIRMED);

        // The driver is assigned one second before the deadline, then the clock moves past it.
        var untilDeadline = Duration.between(Instant.ofEpochMilli(env.currentTimeMillis()), request.deadline());
        env.sleep(untilDeadline.minusSeconds(1));
        assertThat(booking.driverAssigned("driver-7")).isEqualTo(DRIVER_ASSIGNED);
        env.sleep(Duration.ofMinutes(5));

        // The deadline only cancels bookings still waiting for a driver: this one goes on with its ride.
        var view = booking.view();
        assertThat(view.status()).isEqualTo(DRIVER_ASSIGNED);
        assertThat(view.failureReason()).isNull();
        assertThat(view.compensations()).isEmpty();
        assertThat(booking.pickUp()).isEqualTo(PICKED_UP);
        assertThat(booking.dropOff()).isEqualTo(COMPLETED);
        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
    }

    /**
     * Starts a booking and sends a cancel Update while {@code reserveWithSupplier} runs: the activity is held until
     * the Update is accepted, then ends with {@code reservationEnd}, which returns or throws.
     */
    private WorkflowUpdateHandle<BookingStatus> cancelDuringReservation(
            BookingRequest request, Runnable reservationEnd) throws Exception {
        var reservationStarted = new CountDownLatch(1);
        var releaseReservation = new CountDownLatch(1);
        doAnswer(invocation -> {
            reservationStarted.countDown();
            releaseReservation.await(10, TimeUnit.SECONDS);
            reservationEnd.run();
            return null;
        }).when(activities).reserveWithSupplier(any());
        var booking = start(client, request);
        assertThat(reservationStarted.await(10, TimeUnit.SECONDS)).as("reservation started").isTrue();

        // Returns once the workflow has accepted the Update, without waiting for its result.
        var cancel = WorkflowStub.fromTyped(booking)
                .startUpdate("cancel", WorkflowUpdateStage.ACCEPTED, BookingStatus.class, "Customer changed plans");
        releaseReservation.countDown();
        return cancel;
    }

    private static String searchableStatusOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).describe().getTypedSearchAttributes().get(Bookings.BOOKING_STATUS);
    }

    private static ApplicationFailure paymentGatewayUnavailable(int attempt) {
        return ApplicationFailure.newFailure("Payment gateway unavailable (attempt " + attempt + ")",
                "PaymentGatewayUnavailable");
    }
}
