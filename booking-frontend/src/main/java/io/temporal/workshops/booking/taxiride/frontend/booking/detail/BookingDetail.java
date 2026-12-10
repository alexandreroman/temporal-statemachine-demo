package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingView;

/**
 * Everything the detail page shows. The parts come from two Temporal calls with different needs:
 * {@code describe()} is served by the Temporal server alone, while the {@code view()} Query needs a running worker.
 *
 * @param executionStatus   Temporal execution status, from {@code describe()}
 * @param recordedStatus    last business status the workflow recorded on the server (the {@code BookingStatus}
 *                          search attribute), from {@code describe()}; {@code null} until the workflow sets it
 * @param customerName      customer name from the memo, from {@code describe()}
 * @param pickupTime        pickup time from the memo, from {@code describe()}
 * @param pendingActivities activities in progress or waiting for a retry, from {@code describe()}
 * @param view              business state from the Query, {@code null} when the Query failed
 * @param viewError         why the Query failed, {@code null} when it succeeded
 * @param workerUnavailable whether the Query failed for lack of a worker, rather than for another reason; an Update
 *                          sent meanwhile waits on the server until a worker is back
 * @param driverDeadline    latest time to assign a driver, {@code null} when the Query failed
 * @param temporalUiUrl     link to this workflow in the Temporal UI
 * @param stateDiagram      the workflow's state machine laid out for drawing, {@code null} when the Query failed or
 *                          returned no state machine
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record BookingDetail(
        String executionStatus,
        BookingStatus recordedStatus,
        String customerName,
        Instant pickupTime,
        List<PendingActivity> pendingActivities,
        BookingView view,
        String viewError,
        boolean workerUnavailable,
        Instant driverDeadline,
        String temporalUiUrl,
        StateDiagram stateDiagram) {
}
