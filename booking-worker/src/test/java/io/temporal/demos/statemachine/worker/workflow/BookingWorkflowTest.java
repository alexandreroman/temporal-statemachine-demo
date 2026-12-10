package io.temporal.demos.statemachine.worker.workflow;

import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLED;
import static io.temporal.demos.statemachine.api.BookingStatus.CANCELLING;
import static io.temporal.demos.statemachine.api.BookingStatus.COMPLETED;
import static io.temporal.demos.statemachine.api.BookingStatus.CONFIRMED;
import static io.temporal.demos.statemachine.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.demos.statemachine.api.BookingStatus.PICKED_UP;
import static io.temporal.demos.statemachine.api.BookingStatus.REQUESTED;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.awaitStatus;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.currentDetailsOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.metadataOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.registerBookingWorkflow;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.requestWithPickupIn;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.resultOf;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.start;
import static io.temporal.demos.statemachine.worker.workflow.BookingTestFixture.summariesOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import io.temporal.api.enums.v1.EventType;
import io.temporal.api.sdk.v1.WorkflowInteractionDefinition;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.Transition;
import io.temporal.demos.statemachine.worker.activity.BookingActivities;

/**
 * Runs the real workflow against an in-memory Temporal service with mocked activities. The service skips time while
 * the test waits for a result, so a 10-minute timer fires in milliseconds: no running server, no real waiting.
 */
class BookingWorkflowTest {
    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    private BookingActivities activities;

    @BeforeEach
    void setUp() {
        env = newEnvironment();

        var worker = env.newWorker(Bookings.TASK_QUEUE);
        registerBookingWorkflow(worker);
        activities = mockActivities();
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
    void definitionDescribesTheQueryAndUpdates() {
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

    private static String searchableStatusOf(BookingWorkflow booking) {
        return WorkflowStub.fromTyped(booking).describe().getTypedSearchAttributes().get(Bookings.BOOKING_STATUS);
    }

    private static ApplicationFailure paymentGatewayUnavailable(int attempt) {
        return ApplicationFailure.newFailure("Payment gateway unavailable (attempt " + attempt + ")",
                "PaymentGatewayUnavailable");
    }
}
