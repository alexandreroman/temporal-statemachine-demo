package io.temporal.workshops.booking.taxiride.frontend.booking;

import io.temporal.api.enums.v1.WorkflowExecutionStatus;

/** Display names of Temporal execution statuses, shared by the booking list and the detail page. */
public final class ExecutionStatuses {
    private ExecutionStatuses() {
    }

    /** Same names as the {@code ExecutionStatus} values of visibility queries. */
    public static String of(WorkflowExecutionStatus status) {
        return switch (status) {
            case WORKFLOW_EXECUTION_STATUS_RUNNING -> "Running";
            case WORKFLOW_EXECUTION_STATUS_COMPLETED -> "Completed";
            case WORKFLOW_EXECUTION_STATUS_FAILED -> "Failed";
            case WORKFLOW_EXECUTION_STATUS_CANCELED -> "Canceled";
            case WORKFLOW_EXECUTION_STATUS_TERMINATED -> "Terminated";
            case WORKFLOW_EXECUTION_STATUS_CONTINUED_AS_NEW -> "ContinuedAsNew";
            case WORKFLOW_EXECUTION_STATUS_TIMED_OUT -> "TimedOut";
            case WORKFLOW_EXECUTION_STATUS_PAUSED -> "Paused";
            case WORKFLOW_EXECUTION_STATUS_UNSPECIFIED, UNRECOGNIZED -> "Unknown";
        };
    }
}
