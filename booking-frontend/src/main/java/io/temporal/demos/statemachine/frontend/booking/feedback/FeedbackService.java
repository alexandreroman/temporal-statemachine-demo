package io.temporal.demos.statemachine.frontend.booking.feedback;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowFailedException;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowServiceException;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.frontend.FrontendProperties;
import io.temporal.demos.statemachine.frontend.booking.BoundedQueries;
import io.temporal.demos.statemachine.frontend.booking.ExecutionStatuses;
import io.temporal.demos.statemachine.frontend.booking.TemporalUiLinks;
import io.temporal.demos.statemachine.frontend.booking.UpdateRejections;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.web.ErrorResponseException;

/**
 * Reads and rates the feedback child workflow of a booking. The child is a workflow of its own, addressed by its own
 * ID: the booking has usually completed by the time anyone reads or rates its feedback.
 */
@Service
class FeedbackService {
    static final String CLOSED_WITHOUT_RATING = "Feedback workflow closed without a rating";

    private final WorkflowClient client;
    private final BoundedQueries queries;
    private final FrontendProperties properties;

    /**
     * Feedback child workflow ID per booking ID. A booking sets the ID once, when its ride completes, and never
     * changes it: once read, it can be kept for good. Only the first lookup Queries the booking, which needs a worker;
     * after that, reading and rating the feedback work without asking the booking again. One short entry per booking
     * looked at, which is fine for a demo.
     */
    private final Map<String, String> feedbackWorkflowIds = new ConcurrentHashMap<>();

    FeedbackService(WorkflowClient client, BoundedQueries queries, FrontendProperties properties) {
        this.client = client;
        this.queries = queries;
        this.properties = properties;
    }

    /**
     * Reads the booking's feedback child: {@code describe()} for its execution status, plus its {@code view()} Query
     * for the rating, the reminder and the deadline. Empty when the booking has not started a feedback child.
     */
    Optional<FeedbackDetail> feedback(String bookingId) {
        var feedbackWorkflowId = feedbackWorkflowId(bookingId);
        if (feedbackWorkflowId == null) {
            return Optional.empty();
        }

        // Served by the Temporal server alone: once the child's ID is known, its status stays readable with no worker
        // running.
        var description = client.newUntypedWorkflowStub(feedbackWorkflowId).describe();

        // The Query needs a worker, even once the child has closed: the worker replays its history to answer.
        var feedback = client.newWorkflowStub(FeedbackWorkflow.class, feedbackWorkflowId);
        FeedbackView view = null;
        String viewError = null;
        try {
            view = queries.run(feedback::view);
        } catch (WorkflowException e) {
            viewError = BoundedQueries.failureMessage(e);
        }

        return Optional.of(new FeedbackDetail(
                feedbackWorkflowId,
                ExecutionStatuses.of(description.getStatus()),
                view,
                viewError,
                TemporalUiLinks.workflowUrl(
                        properties.temporalUiBaseUrl(), client.getOptions().getNamespace(), feedbackWorkflowId)));
    }

    /**
     * Sends the {@code rate} Update to the booking's feedback child and waits for its answer. Empty when the booking
     * has not started a feedback child. If no worker is running, the Temporal server holds the Update and the call
     * waits until a worker picks it up.
     */
    Optional<RatingResult> rate(String bookingId, int stars, String comment) {
        var feedbackWorkflowId = feedbackWorkflowId(bookingId);
        if (feedbackWorkflowId == null) {
            return Optional.empty();
        }

        var feedback = client.newWorkflowStub(FeedbackWorkflow.class, feedbackWorkflowId);
        try {
            return Optional.of(RatingResult.accepted(feedback.rate(stars, comment)));
        } catch (WorkflowUpdateException e) {
            // The child's validator refused the rating: nothing was written to its history.
            return Optional.of(RatingResult.refused(UpdateRejections.messageOf(e)));
        } catch (WorkflowNotFoundException e) {
            // The child exists (the booking's view names it), so "not found" means it has closed: the server refuses
            // an Update on a closed workflow before any validator could run.
            return Optional.of(RatingResult.refused(closedReason(feedbackWorkflowId)));
        }
    }

    /**
     * Finds the child's ID: from {@link #feedbackWorkflowIds} once known, otherwise from the booking's {@code view()}
     * Query rather than by rebuilding it, since bookings completed before the feedback child existed have none. The
     * Query runs on a worker, which replays the closed booking to answer. Null while the booking has no child, so the
     * next call asks again.
     */
    private String feedbackWorkflowId(String bookingId) {
        var known = feedbackWorkflowIds.get(bookingId);
        if (known != null) {
            return known;
        }

        var booking = client.newWorkflowStub(BookingWorkflow.class, Bookings.workflowId(bookingId));
        String feedbackWorkflowId;
        try {
            feedbackWorkflowId = queries.run(booking::view).feedbackWorkflowId();
        } catch (WorkflowNotFoundException e) {
            // Unknown booking: the JSON error handler answers 404.
            throw e;
        } catch (WorkflowException e) {
            // Checked first and on any subtype, as the detail page does: the SDK does not promise which one carries
            // the server's "no poller" refusal.
            if (BoundedQueries.isWorkerUnavailable(e)) {
                throw lookupFailed(bookingId, HttpStatus.SERVICE_UNAVAILABLE, e);
            }
            if (e instanceof WorkflowServiceException) {
                // The server refused the call or could not be reached: the JSON error handler answers, as for any
                // other Temporal call.
                throw e;
            }
            // The Query reached the workflow, but its view() handler failed.
            throw lookupFailed(bookingId, HttpStatus.BAD_GATEWAY, e);
        }

        if (feedbackWorkflowId != null) {
            feedbackWorkflowIds.put(bookingId, feedbackWorkflowId);
        }
        return feedbackWorkflowId;
    }

    /**
     * Problem detail for a booking Query that failed, with the wording of the detail page: 503 when no worker answered
     * it, 502 when the workflow could not answer it.
     */
    private static ErrorResponseException lookupFailed(
            String bookingId, HttpStatus status, WorkflowException exception) {
        var problem = ProblemDetail.forStatusAndDetail(status, BoundedQueries.failureMessage(exception));
        problem.setTitle("Cannot find the feedback workflow of booking " + bookingId);
        return new ErrorResponseException(status, problem, exception);
    }

    /**
     * Tells why a closed feedback workflow took no rating, from the result it returned: rated, or expired. The server
     * keeps the result of a closed workflow, so reading it needs no worker and returns at once.
     */
    private String closedReason(String feedbackWorkflowId) {
        try {
            var finalState = client.newUntypedWorkflowStub(feedbackWorkflowId).getResult(FeedbackState.class);
            if (finalState == FeedbackState.RATED) {
                return FeedbackWorkflow.RIDE_ALREADY_RATED;
            }
            return FeedbackWorkflow.FEEDBACK_WINDOW_CLOSED;
        } catch (WorkflowFailedException e) {
            // Terminated or cancelled from outside, e.g. in the Temporal UI: the workflow returned no state.
            return CLOSED_WITHOUT_RATING;
        }
    }
}
