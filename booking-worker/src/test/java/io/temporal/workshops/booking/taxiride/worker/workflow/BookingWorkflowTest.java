package io.temporal.workshops.booking.taxiride.worker.workflow;

import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLING;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.COMPLETED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CONFIRMED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.PICKED_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.REQUESTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import java.time.Duration;
import java.time.Instant;

import io.temporal.api.enums.v1.EventType;
import io.temporal.api.enums.v1.IndexedValueType;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.WorkflowImplementationOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.temporal.workshops.booking.taxiride.api.BookingRequest;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.api.DemoOptions;
import io.temporal.workshops.booking.taxiride.api.Transition;
import io.temporal.workshops.booking.taxiride.worker.activity.BookingActivities;

/**
 * Runs the real workflow against an in-memory Temporal service with mocked activities. The service skips time while
 * the test waits for a result, so a 10-minute timer fires in milliseconds: no running server, no real waiting.
 */
class BookingWorkflowTest {
    private static final Duration ASSIGNMENT_LEAD_TIME = Duration.ofMinutes(1);
    private static final DemoOptions NO_FAILURE_NO_LATENCY = new DemoOptions(false, 0, Duration.ZERO);

    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private BookingActivities activities;

    @BeforeEach
    void setUp() {
        env = TestWorkflowEnvironment.newInstance();
        // The in-memory service only accepts search attributes it knows, like a real namespace.
        env.registerSearchAttribute("BookingStatus", IndexedValueType.INDEXED_VALUE_TYPE_KEYWORD);

        var worker = env.newWorker(Bookings.TASK_QUEUE);
        // Same activity options as the worker app, with the shortest allowed backoff.
        var workflowOptions = WorkflowImplementationOptions.newBuilder()
                .setDefaultActivityOptions(BookingActivityOptions.create(Duration.ofSeconds(1)))
                .build();
        worker.registerWorkflowImplementationTypes(workflowOptions, BookingWorkflowImpl.class);
        // Without annotations: Temporal must see the activity interface, not the annotations Mockito would copy.
        activities = mock(BookingActivities.class, withSettings().withoutAnnotations());
        worker.registerActivitiesImplementations(activities);

        env.start();
        client = env.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        env.close();
    }

    @Test
    void happyPathCompletesTheRide() {
        var booking = start(requestWithPickupIn(Duration.ofHours(1)));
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
    }

    @Test
    void pickUpBeforeDriverAssignedIsRejected() {
        var request = requestWithPickupIn(Duration.ofHours(1));
        var booking = start(request);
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
        var booking = start(requestWithPickupIn(Duration.ofHours(1)));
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
    void noDriverBeforeTheDeadlineCancelsTheBooking() {
        var request = requestWithPickupIn(Duration.ofMinutes(10));
        var booking = start(request);

        // Waiting for the result lets the test service skip time: the deadline timer fires at once.
        assertThat(resultOf(booking)).isEqualTo(CANCELLED);

        var view = booking.view();
        assertThat(view.failureReason()).isEqualTo("No driver assigned before the deadline");
        assertThat(view.compensations()).containsExactly("refundPayment", "cancelWithSupplier");
        var cancellation = view.timeline().get(2);
        assertThat(cancellation.to()).isEqualTo(CANCELLING);
        assertThat(cancellation.at()).isAfterOrEqualTo(request.deadline());
    }

    @Test
    void paymentFailingTwiceIsRetriedUntilConfirmed() {
        doThrow(paymentGatewayUnavailable(1), paymentGatewayUnavailable(2))
                .doNothing()
                .when(activities).capturePayment(any());
        var booking = start(requestWithPickupIn(Duration.ofHours(1)));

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
        var booking = start(requestWithPickupIn(Duration.ofHours(1)));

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
        var request = requestWithPickupIn(Duration.ofMinutes(10));
        var booking = start(request);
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

    private BookingRequest requestWithPickupIn(Duration untilPickup) {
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
    private BookingWorkflow start(BookingRequest request) {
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
    private static void awaitStatus(BookingWorkflow booking, BookingStatus expected) {
        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(20))
                .until(() -> booking.view().status() == expected);
    }

    private static BookingStatus resultOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).getResult(BookingStatus.class);
    }

    private static String searchableStatusOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).describe().getTypedSearchAttributes().get(Bookings.BOOKING_STATUS);
    }

    private static ApplicationFailure paymentGatewayUnavailable(int attempt) {
        return ApplicationFailure.newFailure("Payment gateway unavailable (attempt " + attempt + ")",
                "PaymentGatewayUnavailable");
    }
}
