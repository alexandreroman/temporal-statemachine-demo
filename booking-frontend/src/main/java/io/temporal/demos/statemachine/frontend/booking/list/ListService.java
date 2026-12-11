package io.temporal.demos.statemachine.frontend.booking.list;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionMetadata;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.frontend.FrontendProperties;
import io.temporal.demos.statemachine.frontend.booking.ExecutionStatuses;
import io.temporal.demos.statemachine.frontend.booking.RecordedFields;
import org.springframework.stereotype.Service;

/**
 * Lists bookings through Temporal visibility: the frontend never keeps its own copy of the bookings, it asks the
 * Temporal server which booking workflows match a filter.
 */
@Service
class ListService {
    private final WorkflowClient client;
    private final FrontendProperties properties;

    ListService(WorkflowClient client, FrontendProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    /** Lists bookings through visibility, newest first. */
    BookingList list(ListFilter filter, BookingStatus status) {
        var query = visibilityQuery(filter, status, Instant.now(), properties.stuckAfter());
        // Visibility is served by the Temporal server alone, so the list works even when no worker runs. It is
        // eventually consistent, though: a booking may show its previous status for a moment after a transition.
        // A visibility query has no ORDER BY on the dev server's SQL visibility, so limit() keeps the first rows in
        // the server's own order, and only those are sorted by start time.
        var bookings = client.listExecutions(query)
                .limit(properties.listLimit())
                .map(ListService::toSummary)
                .sorted(Comparator.comparing(BookingSummary::startedAt).reversed())
                .toList();
        return new BookingList(query, bookings);
    }

    /**
     * Builds the visibility query for a filter. Every query is restricted to booking workflows; a {@code status}
     * adds a condition on the {@code BookingStatus} search attribute.
     */
    static String visibilityQuery(ListFilter filter, BookingStatus status, Instant now, Duration stuckAfter) {
        var bookingStatus = Bookings.BOOKING_STATUS.getName();
        var clauses = new ArrayList<String>();
        clauses.add("WorkflowType='" + Bookings.WORKFLOW_TYPE + "'");
        switch (filter) {
            case ALL -> {
            }
            case RUNNING -> clauses.add("ExecutionStatus='Running'");
            case STUCK -> {
                // Still waiting for a driver long after the booking started. Instant.toString() is RFC 3339,
                // the format visibility expects for datetime values.
                var startedBefore = now.minus(stuckAfter).truncatedTo(ChronoUnit.SECONDS);
                clauses.add(bookingStatus + "='" + BookingStatus.CONFIRMED + "'");
                clauses.add("StartTime < '" + startedBefore + "'");
            }
        }
        if (status != null) {
            clauses.add(bookingStatus + "='" + status + "'");
        }
        return String.join(" AND ", clauses);
    }

    private static BookingSummary toSummary(WorkflowExecutionMetadata execution) {
        return new BookingSummary(
                bookingIdOf(execution.getExecution().getWorkflowId()),
                RecordedFields.customerName(execution),
                RecordedFields.pickupTime(execution),
                RecordedFields.bookingStatus(execution),
                ExecutionStatuses.of(execution.getStatus()),
                execution.getStartTime());
    }

    /** Inverse of {@link Bookings#workflowId(String)}. */
    private static String bookingIdOf(String workflowId) {
        var prefix = Bookings.workflowId("");
        return workflowId.startsWith(prefix) ? workflowId.substring(prefix.length()) : workflowId;
    }
}
