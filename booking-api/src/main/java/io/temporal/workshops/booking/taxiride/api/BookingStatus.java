package io.temporal.workshops.booking.taxiride.api;

/** Business status of a booking, as seen by customers and operators. */
public enum BookingStatus {
    REQUESTED,
    CONFIRMED,
    DRIVER_ASSIGNED,
    PICKED_UP,
    COMPLETED,
    /** Compensations (refund, supplier cancellation) are running. */
    CANCELLING,
    CANCELLED
}
