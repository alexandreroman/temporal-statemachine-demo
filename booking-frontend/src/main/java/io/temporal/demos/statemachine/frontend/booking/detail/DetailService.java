package io.temporal.demos.statemachine.frontend.booking.detail;

import java.time.Instant;

import com.google.protobuf.Timestamp;
import io.temporal.api.workflow.v1.PendingActivityInfo;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.demos.statemachine.api.BookingView;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.frontend.FrontendProperties;
import io.temporal.demos.statemachine.frontend.booking.BoundedQueries;
import io.temporal.demos.statemachine.frontend.booking.ExecutionStatuses;
import io.temporal.demos.statemachine.frontend.booking.RecordedFields;
import io.temporal.demos.statemachine.frontend.booking.TemporalUiLinks;
import org.springframework.stereotype.Service;

/**
 * Reads one booking from Temporal. Two calls with different needs: {@code describe()} is answered by the Temporal
 * server, while the {@code view()} Query runs inside the workflow, on a worker.
 */
@Service
class DetailService {
    private final WorkflowClient client;
    private final BoundedQueries queries;
    private final FrontendProperties properties;

    DetailService(WorkflowClient client, BoundedQueries queries, FrontendProperties properties) {
        this.client = client;
        this.queries = queries;
        this.properties = properties;
    }

    /**
     * Reads one booking: {@code describe()} for the execution status, the pending activities and what the server
     * recorded (status, customer, pickup time), plus the {@code view()} Query for the live business state.
     */
    BookingDetail detail(String bookingId) {
        var workflowId = Bookings.workflowId(bookingId);

        // describe() is answered by the Temporal server from the execution's state: it works even with no worker,
        // which is how the page keeps showing retries in progress while the worker is stopped.
        var description = client.newUntypedWorkflowStub(workflowId).describe();

        // The Query, on the other hand, runs inside the workflow, on a worker. It is strongly consistent (it reads
        // the live state, unlike visibility) but fails when no worker answers within the query timeout.
        var workflow = client.newWorkflowStub(BookingWorkflow.class, workflowId);
        BookingView view = null;
        String viewError = null;
        boolean workerUnavailable = false;
        try {
            view = queries.run(workflow::view);
        } catch (WorkflowException e) {
            workerUnavailable = BoundedQueries.isWorkerUnavailable(e);
            viewError = BoundedQueries.failureMessage(e);
        }

        return toDetail(description, view, viewError, workerUnavailable, temporalUiUrl(workflowId));
    }

    /**
     * Combines the server's description with the Query's answer. The recorded status, customer and pickup time are
     * always filled from {@code describe()}: the page shows them when the Query fails, so a stopped worker never
     * makes a booking look gone while the server still holds it.
     */
    static BookingDetail toDetail(
            WorkflowExecutionDescription description,
            BookingView view,
            String viewError,
            boolean workerUnavailable,
            String temporalUiUrl) {
        var pendingActivities = description.getRawDescription().getPendingActivitiesList().stream()
                .map(DetailService::toPendingActivity)
                .toList();

        // describe() reads the search attribute from the execution's own state, so the recorded status is the last
        // one the workflow upserted, without visibility's indexing delay.
        return new BookingDetail(
                ExecutionStatuses.of(description.getStatus()),
                RecordedFields.bookingStatus(description),
                RecordedFields.customerName(description),
                RecordedFields.pickupTime(description),
                pendingActivities,
                view,
                viewError,
                workerUnavailable,
                view == null ? null : view.request().deadline(),
                temporalUiUrl,
                StateDiagram.of(view));
    }

    private String temporalUiUrl(String workflowId) {
        return TemporalUiLinks.workflowUrl(
                properties.temporalUiBaseUrl(), client.getOptions().getNamespace(), workflowId);
    }

    private static PendingActivity toPendingActivity(PendingActivityInfo activity) {
        var lastFailure = activity.hasLastFailure() ? activity.getLastFailure().getMessage() : null;
        var nextAttemptTime = activity.hasNextAttemptScheduleTime()
                ? toInstant(activity.getNextAttemptScheduleTime())
                : null;
        return new PendingActivity(
                activity.getActivityType().getName(),
                activity.getState().name().replace("PENDING_ACTIVITY_STATE_", ""),
                activity.getAttempt(),
                lastFailure,
                nextAttemptTime);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }
}
