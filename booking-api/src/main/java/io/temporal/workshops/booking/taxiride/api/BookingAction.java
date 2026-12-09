package io.temporal.workshops.booking.taxiride.api;

/** Actions an operator can trigger on a booking; each one maps to an Update of {@link BookingWorkflow}. */
public enum BookingAction {
    ASSIGN_DRIVER,
    PICK_UP,
    DROP_OFF,
    CANCEL
}
