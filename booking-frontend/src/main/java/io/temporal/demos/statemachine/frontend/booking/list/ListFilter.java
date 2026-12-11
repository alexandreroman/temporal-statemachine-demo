package io.temporal.demos.statemachine.frontend.booking.list;

/** Filters offered by the booking list; each one adds a clause to the visibility query. */
enum ListFilter {
    ALL,
    RUNNING,
    /** Still {@code CONFIRMED}, started more than {@code stuck-after} ago: waiting for a driver. */
    STUCK
}
