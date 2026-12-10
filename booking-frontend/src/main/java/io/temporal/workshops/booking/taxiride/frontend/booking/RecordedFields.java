package io.temporal.workshops.booking.taxiride.frontend.booking;

import java.time.Instant;

import io.temporal.client.WorkflowExecutionMetadata;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.Bookings;

/**
 * Decodes what the Temporal server keeps about a booking outside its history: the {@code BookingStatus} search
 * attribute and the memo. Shared by the booking list (visibility) and the detail page ({@code describe()}), which both
 * hand out a {@link WorkflowExecutionMetadata}. Each method returns {@code null} when the server has no such value.
 */
public final class RecordedFields {
    private RecordedFields() {
    }

    /**
     * Last status the workflow recorded. The workflow upserts this search attribute on every transition, so it is
     * missing only before the workflow's first task has run.
     */
    public static BookingStatus bookingStatus(WorkflowExecutionMetadata execution) {
        var status = execution.getTypedSearchAttributes().get(Bookings.BOOKING_STATUS);
        return status == null ? null : BookingStatus.valueOf(status);
    }

    /** Customer name from the memo the frontend attaches when it starts the booking. */
    public static String customerName(WorkflowExecutionMetadata execution) {
        return (String) execution.getMemo(Bookings.MEMO_CUSTOMER_NAME, String.class);
    }

    /** Pickup time from the memo, where it is stored as ISO-8601 text. */
    public static Instant pickupTime(WorkflowExecutionMetadata execution) {
        var pickupTime = (String) execution.getMemo(Bookings.MEMO_PICKUP_TIME, String.class);
        return pickupTime == null ? null : Instant.parse(pickupTime);
    }
}
