package io.temporal.workshops.booking.taxiride.worker.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;

class BookingTransitionsTest {

    @Test
    void rejectionListsEveryStatusLeadingToTheTarget() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BookingTransitions.checkAllowed(BookingStatus.PICKED_UP, BookingAction.CANCEL))
                .withMessage("Cannot cancel: booking is PICKED_UP, expected one of REQUESTED, CONFIRMED, "
                        + "DRIVER_ASSIGNED");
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
}
