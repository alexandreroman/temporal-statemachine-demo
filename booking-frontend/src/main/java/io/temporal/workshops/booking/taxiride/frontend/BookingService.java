package io.temporal.workshops.booking.taxiride.frontend;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import com.google.protobuf.Timestamp;
import io.grpc.Context;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.workflow.v1.PendingActivityInfo;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowExecutionMetadata;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingRequest;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingView;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.api.DemoOptions;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Every call the frontend makes to Temporal. The frontend is a client only: workflows run on the worker, and this
 * class starts them, lists them, reads their state and sends them Updates.
 */
@Service
class BookingService {

    static final String WORKER_UNAVAILABLE = "Worker unavailable — the Query needs a running worker";

    /** How long the detail page waits for the {@code view()} Query before reporting the worker as unavailable. */
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingService.class);

    private static final List<String> CUSTOMERS = List.of(
            "Alice Martin", "Bob Durand", "Chloe Bernard", "David Petit", "Emma Robert",
            "Felix Richard", "Grace Moreau", "Hugo Laurent", "Ines Simon", "Jules Michel");

    private static final List<String> ADDRESSES = List.of(
            "Central Station", "Airport Terminal 2", "City Hall", "Convention Center", "Old Harbour",
            "University Campus", "Grand Hotel", "Riverside Park", "Business District", "Opera House");

    private final WorkflowClient client;
    private final FrontendProperties properties;
    /** Cancels a Query call when its deadline passes; gRPC needs a scheduler for that. */
    private final ScheduledExecutorService queryDeadlines = Executors.newSingleThreadScheduledExecutor();

    BookingService(WorkflowClient client, FrontendProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @PreDestroy
    void shutdown() {
        queryDeadlines.shutdownNow();
    }

    /** Starts a booking from the form and returns its booking ID. */
    String start(NewBookingForm form) {
        var demo = new DemoOptions(
                form.supplierRejects(),
                form.paymentTransientFailures(),
                Duration.ofMillis(form.activityLatencyMillis()));
        var request = new BookingRequest(
                newBookingId(),
                form.customerName(),
                form.pickupAddress(),
                form.dropoffAddress(),
                form.pickupTime().atZone(ZoneId.systemDefault()).toInstant(),
                Duration.ofSeconds(form.assignmentLeadTimeSeconds()),
                demo);
        start(request);
        return request.bookingId();
    }

    /** Starts {@code count} happy-path bookings with random customers and addresses. */
    CreatedBookings createRandom(int count) {
        var random = ThreadLocalRandom.current();
        var bookingIds = new ArrayList<String>();
        for (var i = 0; i < count; i++) {
            var pickup = ADDRESSES.get(random.nextInt(ADDRESSES.size()));
            var dropoff = ADDRESSES.get(random.nextInt(ADDRESSES.size()));
            var pickupIn = Duration.ofSeconds(random.nextLong(5 * 60, 15 * 60 + 1));
            var request = new BookingRequest(
                    newBookingId(),
                    CUSTOMERS.get(random.nextInt(CUSTOMERS.size())),
                    pickup,
                    dropoff,
                    Instant.now().plus(pickupIn),
                    Duration.ofMinutes(1),
                    DemoOptions.defaults());
            start(request);
            bookingIds.add(request.bookingId());
        }
        return new CreatedBookings(bookingIds);
    }

    /** Lists bookings through visibility, newest first. */
    BookingList list(ListFilter filter, BookingStatus status) {
        var query = visibilityQuery(filter, status, Instant.now(), properties.stuckAfter());
        // Visibility is served by the Temporal server alone, so the list works even when no worker runs. It is
        // eventually consistent, though: a booking may show its previous status for a moment after a transition.
        var bookings = client.listExecutions(query)
                .limit(properties.listLimit())
                .map(BookingService::toSummary)
                .sorted(Comparator.comparing(BookingSummary::startedAt).reversed())
                .toList();
        return new BookingList(query, bookings);
    }

    /**
     * Reads one booking: {@code describe()} for the execution status and pending activities, plus the
     * {@code view()} Query for the business state.
     */
    BookingDetail detail(String bookingId) {
        var workflowId = Bookings.workflowId(bookingId);

        // describe() is answered by the Temporal server from the execution's state: it works even with no worker,
        // which is how the page keeps showing retries in progress while the worker is stopped.
        var description = client.newUntypedWorkflowStub(workflowId).describe();
        var pendingActivities = description.getRawDescription().getPendingActivitiesList().stream()
                .map(BookingService::toPendingActivity)
                .toList();

        // The Query, on the other hand, runs inside the workflow, on a worker. It is strongly consistent (it reads
        // the live state, unlike visibility) but fails when no worker answers within the query timeout.
        BookingView view = null;
        String viewError = null;
        try {
            view = queryView(workflowId);
        } catch (WorkflowException e) {
            viewError = queryErrorMessage(e);
        }

        return new BookingDetail(
                bookingId,
                workflowId,
                executionStatus(description.getStatus()),
                pendingActivities,
                view,
                viewError,
                view == null ? null : view.request().deadline(),
                temporalUiUrl(workflowId));
    }

    /**
     * Sends the Update matching {@code action} and waits for its result. If no worker is running, the call waits
     * until one picks the Update up.
     */
    ActionResult update(String bookingId, BookingAction action, ActionRequest input) {
        var workflow = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(bookingId));
        try {
            var status = switch (action) {
                case ASSIGN_DRIVER -> workflow.driverAssigned(input.driverId());
                case PICK_UP -> workflow.pickUp();
                case DROP_OFF -> workflow.dropOff();
                case CANCEL -> workflow.cancel(input.reason());
            };
            return ActionResult.accepted(status);
        } catch (WorkflowUpdateException e) {
            // The workflow's validator rejected the Update: nothing was written to the history.
            return ActionResult.rejected(rejectionMessage(e));
        }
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

    /**
     * Extracts the validator's message from a rejected Update. The exception thrown by the validator reaches the
     * client as an {@link ApplicationFailure} somewhere in the cause chain; its original message is the text the
     * validator wrote, without the type prefix Temporal adds to {@code getMessage()}.
     */
    static String rejectionMessage(WorkflowUpdateException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ApplicationFailure failure) {
                return failure.getOriginalMessage();
            }
        }
        return exception.getMessage();
    }

    private void start(BookingRequest request) {
        var options = WorkflowOptions.newBuilder()
                // One workflow ID per booking: Temporal refuses to start a second execution with the same ID.
                .setWorkflowId(Bookings.workflowId(request.bookingId()))
                .setTaskQueue(Bookings.TASK_QUEUE)
                // The memo comes back with list results, so the list shows customer and pickup time without
                // querying each workflow. The time is stored as text so it reads well in the Temporal UI.
                .setMemo(Map.of(
                        Bookings.MEMO_CUSTOMER_NAME, request.customerName(),
                        Bookings.MEMO_PICKUP_TIME, request.pickupTime().toString()))
                .build();
        var workflow = client.newWorkflowStub(BookingWorkflow.class, options);
        // Returns as soon as the server has recorded the start: the workflow itself runs on the worker.
        WorkflowClient.start(workflow::book, request);
        LOGGER.atInfo()
                .setMessage("Booking started")
                .addKeyValue("bookingId", request.bookingId())
                .log();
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

    private static String queryErrorMessage(WorkflowException exception) {
        // A missing worker shows up either as the query deadline expiring or, once the server has noticed that
        // nobody polls the task queue, as an immediate FAILED_PRECONDITION.
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpcError) {
                var code = grpcError.getStatus().getCode();
                if (code == Status.Code.DEADLINE_EXCEEDED || code == Status.Code.FAILED_PRECONDITION) {
                    return WORKER_UNAVAILABLE;
                }
            }
        }
        return "Query failed: " + exception.getMessage();
    }

    private static String newBookingId() {
        // Six hex digits: short enough to read aloud during the demo.
        return "%06x".formatted(ThreadLocalRandom.current().nextInt(0x1000000));
    }

    private static BookingSummary toSummary(WorkflowExecutionMetadata execution) {
        var customerName = (String) execution.getMemo(Bookings.MEMO_CUSTOMER_NAME, String.class);
        var pickupTime = (String) execution.getMemo(Bookings.MEMO_PICKUP_TIME, String.class);
        var bookingStatus = execution.getTypedSearchAttributes().get(Bookings.BOOKING_STATUS);
        return new BookingSummary(
                bookingIdOf(execution.getExecution().getWorkflowId()),
                customerName,
                pickupTime == null ? null : Instant.parse(pickupTime),
                bookingStatus == null ? null : BookingStatus.valueOf(bookingStatus),
                executionStatus(execution.getStatus()),
                execution.getStartTime());
    }

    /** Inverse of {@link Bookings#workflowId(String)}. */
    private static String bookingIdOf(String workflowId) {
        var prefix = Bookings.workflowId("");
        return workflowId.startsWith(prefix) ? workflowId.substring(prefix.length()) : workflowId;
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

    /** Same names as the {@code ExecutionStatus} values of visibility queries. */
    private static String executionStatus(WorkflowExecutionStatus status) {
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
