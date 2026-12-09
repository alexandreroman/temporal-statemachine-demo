package io.temporal.workshops.booking.taxiride.frontend;

/**
 * Optional input of an action: {@code driverId} for {@code ASSIGN_DRIVER}, {@code reason} for {@code CANCEL}.
 */
record ActionRequest(String driverId, String reason) {

    static final ActionRequest EMPTY = new ActionRequest(null, null);
}
