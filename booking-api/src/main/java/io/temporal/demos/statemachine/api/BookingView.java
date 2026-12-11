package io.temporal.demos.statemachine.api;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Snapshot of a booking returned by the {@link BookingWorkflow#view()} Query. The frontend renders it as-is: it
 * holds no business rule of its own, so even the available actions come from the workflow.
 *
 * @param request            the original request
 * @param status             current status
 * @param driverId           assigned driver, {@code null} until one is assigned
 * @param timeline           every transition, oldest first: pure state-machine steps, which the state diagram reads to
 *                           mark the path taken; Signals are listed apart, in {@code signals}
 * @param compensations      names of the compensations that ran, in execution order
 * @param failureReason      why the booking was cancelled, {@code null} otherwise
 * @param availableActions   actions accepted in the current status
 * @param stateMachine       every transition the workflow allows: its own table, sent with each booking so the UI can
 *                           draw the state machine without knowing any rule
 * @param driverEta          latest driver ETA, {@code null} when none was reported or once the status is no longer
 *                           {@code DRIVER_ASSIGNED}
 * @param signals            every Signal received, applied or ignored, oldest first
 * @param feedbackWorkflowId ID of the {@link FeedbackWorkflow} child started once the ride completed, {@code null}
 *                           until its start is recorded, for a cancelled booking, and when the child could not start.
 *                           Read it from here rather than rebuild it: bookings completed before the feedback child
 *                           existed have none
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingView(
        BookingRequest request,
        BookingStatus status,
        String driverId,
        List<Transition> timeline,
        List<String> compensations,
        String failureReason,
        List<BookingAction> availableActions,
        List<AllowedTransition> stateMachine,
        DriverEta driverEta,
        List<ReceivedSignal> signals,
        String feedbackWorkflowId) {
    // NON_DEFAULT leaves empty lists out of the payload, so Jackson rebuilds them as null: turn them back into
    // empty lists so a view is equal to itself after a trip through Temporal.
    public BookingView {
        timeline = timeline == null ? List.of() : timeline;
        compensations = compensations == null ? List.of() : compensations;
        availableActions = availableActions == null ? List.of() : availableActions;
        stateMachine = stateMachine == null ? List.of() : stateMachine;
        signals = signals == null ? List.of() : signals;
    }
}
