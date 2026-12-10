package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.google.protobuf.Timestamp;
import io.grpc.Context;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.temporal.api.workflow.v1.PendingActivityInfo;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.workshops.booking.taxiride.api.BookingView;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.frontend.FrontendProperties;
import io.temporal.workshops.booking.taxiride.frontend.booking.ExecutionStatuses;
import io.temporal.workshops.booking.taxiride.frontend.booking.RecordedFields;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Reads one booking from Temporal. Two calls with different needs: {@code describe()} is answered by the Temporal
 * server, while the {@code view()} Query runs inside the workflow, on a worker.
 */
@Service
class DetailService {
    private static final String WORKER_UNAVAILABLE = "Worker unavailable — the Query needs a running worker";

    /** How long the detail page waits for the {@code view()} Query before reporting the worker as unavailable. */
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);

    private final WorkflowClient client;
    private final FrontendProperties properties;
    /** Cancels a Query call when its deadline passes; gRPC needs a scheduler for that. */
    private final ScheduledExecutorService queryDeadlines = Executors.newSingleThreadScheduledExecutor();

    DetailService(WorkflowClient client, FrontendProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @PreDestroy
    void shutdown() {
        queryDeadlines.shutdownNow();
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
        BookingView view = null;
        String viewError = null;
        boolean workerUnavailable = false;
        try {
            view = queryView(workflowId);
        } catch (WorkflowException e) {
            workerUnavailable = isWorkerUnavailable(e);
            viewError = workerUnavailable ? WORKER_UNAVAILABLE : "Query failed: " + e.getMessage();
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

    /**
     * Runs the {@code view()} Query within {@link #QUERY_TIMEOUT}. A Query that gets no answer is retried by the SDK
     * for up to a minute, so the bound is set on the gRPC {@link Context}: both the call and its retries stop once
     * the deadline passes.
     */
    private BookingView queryView(String workflowId) {
        var workflow = client.newWorkflowStub(BookingWorkflow.class, workflowId);
        var context = Context.current()
                .withDeadlineAfter(QUERY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS, queryDeadlines);
        var previous = context.attach();
        try {
            return workflow.view();
        } finally {
            context.detach(previous);
            context.cancel(null);
        }
    }

    private String temporalUiUrl(String workflowId) {
        return UriComponentsBuilder.fromUriString(properties.temporalUiBaseUrl())
                .pathSegment("namespaces", client.getOptions().getNamespace(), "workflows", workflowId)
                .toUriString();
    }

    private static boolean isWorkerUnavailable(WorkflowException exception) {
        // A missing worker shows up either as the query deadline expiring or, once the server has noticed that
        // nobody polls the task queue, as an immediate FAILED_PRECONDITION.
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpcError) {
                var code = grpcError.getStatus().getCode();
                if (code == Status.Code.DEADLINE_EXCEEDED || code == Status.Code.FAILED_PRECONDITION) {
                    return true;
                }
            }
        }
        return false;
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
