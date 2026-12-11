package io.temporal.demos.statemachine.api;

import io.temporal.common.SearchAttributeKey;

/**
 * Names shared by the worker and the frontend. Both sides must agree on them, so they live in the contract.
 */
public final class Bookings {
    /** Task queue polled by the worker; the frontend starts workflows on it. */
    public static final String TASK_QUEUE = "taxi-booking";

    /** Workflow type: Temporal defaults it to the simple name of the workflow interface. */
    public static final String WORKFLOW_TYPE = "BookingWorkflow";

    /**
     * Custom search attribute holding the business status. The workflow upserts it on every transition so the
     * frontend can list and filter bookings through visibility, without querying each workflow.
     */
    public static final SearchAttributeKey<String> BOOKING_STATUS = SearchAttributeKey.forKeyword("BookingStatus");

    /** Memo keys: immutable data attached at start and returned by list calls, but not searchable. */
    public static final String MEMO_CUSTOMER_NAME = "customerName";
    public static final String MEMO_PICKUP_TIME = "pickupTime";

    private Bookings() {
    }

    /**
     * Derives the workflow ID from the business ID. Temporal guarantees a single running workflow per ID, so the same
     * booking can never run twice at once.
     */
    public static String workflowId(String bookingId) {
        return "booking-" + bookingId;
    }

    /**
     * Derives the ID of a booking's feedback child workflow from the business ID. The ID is predictable, so anyone
     * can address the feedback by ID, even once the booking has completed and stopped tracking its child.
     */
    public static String feedbackWorkflowId(String bookingId) {
        return workflowId(bookingId) + "-feedback";
    }
}
