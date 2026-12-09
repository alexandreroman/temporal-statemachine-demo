package io.temporal.workshops.booking.taxiride.worker.workflow;

import static io.temporal.workshops.booking.taxiride.api.BookingAction.ASSIGN_DRIVER;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.CANCEL;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.DROP_OFF;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.PICK_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLING;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.COMPLETED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CONFIRMED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.PICKED_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.REQUESTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

import io.temporal.workshops.booking.taxiride.api.AllowedTransition;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;

class BookingTransitionsTest {
    @Test
    void rejectionListsTheActionsAllowedNow() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(
                        BookingStatus.DRIVER_ASSIGNED, BookingAction.ASSIGN_DRIVER))
                .withMessage("Cannot assign a driver: booking is DRIVER_ASSIGNED. Allowed now: PICK_UP, CANCEL.");
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(BookingStatus.PICKED_UP, BookingAction.CANCEL))
                .withMessage("Cannot cancel: booking is PICKED_UP. Allowed now: DROP_OFF.");
    }

    @Test
    void rejectionInAFinalStatusSaysSo() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(BookingStatus.COMPLETED, BookingAction.CANCEL))
                .withMessage("Cannot cancel: booking is COMPLETED, a final status.");
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(BookingStatus.CANCELLED, BookingAction.PICK_UP))
                .withMessage("Cannot pick up: booking is CANCELLED, a final status.");
    }

    @Test
    void rejectionBeforeTheFirstStatusSaysTheBookingHasNotStarted() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(null, BookingAction.CANCEL))
                .withMessage("Cannot cancel: the booking has not started yet");
    }

    @Test
    void rejectionDuringCancellationExplainsTheRace() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(
                        BookingStatus.CANCELLING, BookingAction.ASSIGN_DRIVER))
                .withMessage("Cannot assign a driver: a cancellation is in progress");
    }

    @Test
    void availableActionsFollowTheTable() {
        assertThat(BookingTransitions.availableActions(BookingStatus.REQUESTED))
                .containsExactly(BookingAction.CANCEL);
        assertThat(BookingTransitions.availableActions(BookingStatus.CONFIRMED))
                .containsExactly(BookingAction.ASSIGN_DRIVER, BookingAction.CANCEL);
        assertThat(BookingTransitions.availableActions(BookingStatus.PICKED_UP))
                .containsExactly(BookingAction.DROP_OFF);
        assertThat(BookingTransitions.availableActions(BookingStatus.CANCELLING)).isEmpty();
    }

    @Test
    void allTransitionsListTheTableInDeclarationOrder() {
        assertThat(BookingTransitions.allTransitions()).containsExactly(
                new AllowedTransition(REQUESTED, CONFIRMED, null),
                new AllowedTransition(REQUESTED, CANCELLING, CANCEL),
                new AllowedTransition(CONFIRMED, DRIVER_ASSIGNED, ASSIGN_DRIVER),
                new AllowedTransition(CONFIRMED, CANCELLING, CANCEL),
                new AllowedTransition(DRIVER_ASSIGNED, PICKED_UP, PICK_UP),
                new AllowedTransition(DRIVER_ASSIGNED, CANCELLING, CANCEL),
                new AllowedTransition(PICKED_UP, COMPLETED, DROP_OFF),
                new AllowedTransition(CANCELLING, CANCELLED, null));
    }
}
