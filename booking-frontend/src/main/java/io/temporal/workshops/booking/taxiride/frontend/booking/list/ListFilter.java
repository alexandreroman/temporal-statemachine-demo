package io.temporal.workshops.booking.taxiride.frontend.booking.list;

/** Filters offered by the booking list; each one adds a clause to the visibility query. */
enum ListFilter {
    ALL,
    RUNNING,
    /** Confirmed for a while, still waiting for a driver. */
    STUCK
}
