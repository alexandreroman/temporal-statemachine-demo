package io.temporal.workshops.booking.taxiride.api;

import java.util.List;

/**
 * Snapshot of a booking returned by the {@link BookingWorkflow#view()} Query. The frontend renders it as-is: it
 * holds no business rule of its own, so even the available actions come from the workflow.
 *
 * @param request          the original request
 * @param status           current status
 * @param driverId         assigned driver, {@code null} until one is assigned
 * @param timeline         every transition, oldest first
 * @param compensations    names of the compensations that ran, in execution order
 * @param failureReason    why the booking was cancelled, {@code null} otherwise
 * @param availableActions actions accepted in the current status
 */
public record BookingView(
        BookingRequest request,
        BookingStatus status,
        String driverId,
        List<Transition> timeline,
        List<String> compensations,
        String failureReason,
        List<BookingAction> availableActions) {
}
