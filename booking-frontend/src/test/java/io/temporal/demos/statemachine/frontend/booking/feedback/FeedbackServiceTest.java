package io.temporal.demos.statemachine.frontend.booking.feedback;

import static io.temporal.api.enums.v1.WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_COMPLETED;
import static io.temporal.api.enums.v1.WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

import io.grpc.Status;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.EventType;
import io.temporal.api.enums.v1.RetryState;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.workflow.v1.WorkflowExecutionInfo;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.client.WorkflowFailedException;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowQueryException;
import io.temporal.client.WorkflowServiceException;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.demos.statemachine.api.BookingView;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.FeedbackRequest;
import io.temporal.demos.statemachine.api.FeedbackState;
import io.temporal.demos.statemachine.api.FeedbackView;
import io.temporal.demos.statemachine.api.FeedbackWorkflow;
import io.temporal.demos.statemachine.frontend.FrontendProperties;
import io.temporal.demos.statemachine.frontend.booking.BoundedQueries;
import io.temporal.failure.ApplicationFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

class FeedbackServiceTest {
    private static final String BOOKING_ID = "8f3a2c";
    private static final String FEEDBACK_ID = "booking-8f3a2c-feedback";
    private static final WorkflowExecution BOOKING_EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();
    private static final WorkflowExecution FEEDBACK_EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId(FEEDBACK_ID).build();
    private static final FeedbackView RATED_VIEW = new FeedbackView(
            new FeedbackRequest(BOOKING_ID, "Bob Durand", "driver-42"),
            FeedbackState.RATED,
            4,
            "Smooth ride",
            Instant.parse("2026-12-09T10:16:30Z"),
            false,
            Instant.parse("2026-12-09T10:16:00Z"),
            Instant.parse("2026-12-09T10:17:30Z"));

    private final WorkflowClient client = mock(WorkflowClient.class);
    private final BookingWorkflow booking = mock(BookingWorkflow.class);
    private final FeedbackWorkflow feedback = mock(FeedbackWorkflow.class);
    private final WorkflowStub untypedFeedback = mock(WorkflowStub.class);
    private final BoundedQueries queries = mock(BoundedQueries.class);
    private final FeedbackService service = new FeedbackService(
            client, queries, new FrontendProperties("http://localhost:8233", Duration.ofMinutes(2), 50));

    @BeforeEach
    void setUp() {
        when(client.newWorkflowStub(BookingWorkflow.class, "booking-8f3a2c")).thenReturn(booking);
        when(client.newWorkflowStub(FeedbackWorkflow.class, FEEDBACK_ID)).thenReturn(feedback);
        when(client.newUntypedWorkflowStub(FEEDBACK_ID)).thenReturn(untypedFeedback);
        when(client.getOptions()).thenReturn(WorkflowClientOptions.newBuilder().setNamespace("default").build());
        // No deadline in a unit test: run each Query as is.
        when(queries.run(any())).thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(0).get());
    }

    @Test
    void noFeedbackChildMeansNothingToReadOrRate() {
        when(booking.view()).thenReturn(bookingView(null));

        assertThat(service.feedback(BOOKING_ID)).isEmpty();
        assertThat(service.rate(BOOKING_ID, 5, null)).isEmpty();
        verify(feedback, never()).rate(anyInt(), any());
    }

    @Test
    void feedbackCombinesTheChildStatusWithItsView() {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        when(untypedFeedback.describe()).thenReturn(describe(WORKFLOW_EXECUTION_STATUS_COMPLETED));
        when(feedback.view()).thenReturn(RATED_VIEW);

        var detail = service.feedback(BOOKING_ID).orElseThrow();

        assertThat(detail.feedbackWorkflowId()).isEqualTo(FEEDBACK_ID);
        assertThat(detail.executionStatus()).isEqualTo("Completed");
        assertThat(detail.view()).isEqualTo(RATED_VIEW);
        assertThat(detail.viewError()).isNull();
        assertThat(detail.temporalUiUrl())
                .isEqualTo("http://localhost:8233/namespaces/default/workflows/booking-8f3a2c-feedback");
    }

    // The status comes from the server and stays readable; only the Query needs a worker.
    @Test
    void feedbackKeepsTheStatusWhenTheQueryFails() {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        when(untypedFeedback.describe()).thenReturn(describe(WORKFLOW_EXECUTION_STATUS_RUNNING));
        when(feedback.view()).thenThrow(new WorkflowServiceException(
                FEEDBACK_EXECUTION, "FeedbackWorkflow", Status.DEADLINE_EXCEEDED.asRuntimeException()));

        var detail = service.feedback(BOOKING_ID).orElseThrow();

        assertThat(detail.executionStatus()).isEqualTo("Running");
        assertThat(detail.view()).isNull();
        assertThat(detail.viewError()).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
    }

    // The child's ID comes from the booking's Query, which needs a worker: without one, the first lookup fails with
    // the detail page's wording rather than a raw SDK error.
    @Test
    void firstLookupWithNoWorkerAnswersServiceUnavailable() {
        when(booking.view()).thenThrow(new WorkflowServiceException(
                BOOKING_EXECUTION, "BookingWorkflow", Status.DEADLINE_EXCEEDED.asRuntimeException()));

        assertThatThrownBy(() -> service.feedback(BOOKING_ID))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getBody().getDetail()).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
                });
        assertThatThrownBy(() -> service.rate(BOOKING_ID, 5, null))
                .isInstanceOfSatisfying(ErrorResponseException.class, e ->
                        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    // The "no poller" refusal means no worker whichever SDK exception carries it, not only a WorkflowServiceException.
    @Test
    void firstLookupRefusedForLackOfPollerAnswersServiceUnavailable() {
        var noPoller = Status.FAILED_PRECONDITION
                .withDescription("No poller seen for task queue recently, worker may be down.")
                .asRuntimeException();
        when(booking.view()).thenThrow(new WorkflowQueryException(BOOKING_EXECUTION, "BookingWorkflow", noPoller));

        assertThatThrownBy(() -> service.feedback(BOOKING_ID))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getBody().getDetail()).isEqualTo(BoundedQueries.WORKER_UNAVAILABLE);
                });
    }

    @Test
    void firstLookupFailingInTheWorkflowAnswersBadGateway() {
        when(booking.view()).thenThrow(new WorkflowQueryException(
                BOOKING_EXECUTION, "BookingWorkflow", new IllegalStateException("view failed")));

        assertThatThrownBy(() -> service.feedback(BOOKING_ID))
                .isInstanceOfSatisfying(ErrorResponseException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getBody().getDetail()).startsWith("Query failed: ");
                });
    }

    // A worker is there but fails the booking's workflow task: the server's refusal is left to the JSON error handler,
    // which answers it like any other Temporal call (502).
    @Test
    void firstLookupRefusedByTheServerIsLeftToTheErrorHandler() {
        var refusal = new WorkflowServiceException(BOOKING_EXECUTION, "BookingWorkflow", Status.FAILED_PRECONDITION
                .withDescription("Cannot query workflow due to Workflow Task in failed state.")
                .asRuntimeException());
        when(booking.view()).thenThrow(refusal);

        assertThatThrownBy(() -> service.feedback(BOOKING_ID)).isSameAs(refusal);
    }

    // Left to the JSON error handler, which answers 404.
    @Test
    void unknownBookingIsNotFound() {
        when(booking.view()).thenThrow(new WorkflowNotFoundException(BOOKING_EXECUTION, "BookingWorkflow", null));

        assertThatThrownBy(() -> service.feedback(BOOKING_ID)).isInstanceOf(WorkflowNotFoundException.class);
    }

    // The booking never changes its child's ID: once read, the service stops asking, so reading and rating the
    // feedback keep working after every worker has stopped.
    @Test
    void childIdIsLookedUpOnlyOnce() {
        when(booking.view())
                .thenReturn(bookingView(FEEDBACK_ID))
                .thenThrow(new WorkflowServiceException(
                        BOOKING_EXECUTION, "BookingWorkflow", Status.DEADLINE_EXCEEDED.asRuntimeException()));
        when(untypedFeedback.describe()).thenReturn(describe(WORKFLOW_EXECUTION_STATUS_RUNNING));
        when(feedback.view()).thenReturn(RATED_VIEW);
        when(feedback.rate(4, "Smooth ride")).thenReturn(RATED_VIEW);

        assertThat(service.feedback(BOOKING_ID)).isPresent();
        assertThat(service.feedback(BOOKING_ID)).isPresent();
        assertThat(service.rate(BOOKING_ID, 4, "Smooth ride")).isPresent();

        verify(booking, times(1)).view();
    }

    // Before the ride completes, the booking has no child yet: nothing is cached, so the next call asks again.
    @Test
    void missingChildIsLookedUpAgain() {
        when(booking.view()).thenReturn(bookingView(null), bookingView(FEEDBACK_ID));
        when(untypedFeedback.describe()).thenReturn(describe(WORKFLOW_EXECUTION_STATUS_RUNNING));
        when(feedback.view()).thenReturn(RATED_VIEW);

        assertThat(service.feedback(BOOKING_ID)).isEmpty();
        assertThat(service.feedback(BOOKING_ID)).isPresent();
    }

    @Test
    void acceptedRatingReturnsTheView() {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        when(feedback.rate(4, "Smooth ride")).thenReturn(RATED_VIEW);

        var result = service.rate(BOOKING_ID, 4, "Smooth ride").orElseThrow();

        assertThat(result.ok()).isTrue();
        assertThat(result.message()).isEqualTo("Ride rated 4/5");
        assertThat(result.view()).isEqualTo(RATED_VIEW);
    }

    @Test
    void refusedRatingRelaysTheValidatorMessage() {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        var validatorFailure = ApplicationFailure.newFailure(
                "Stars must be between 1 and 5", "java.lang.IllegalArgumentException");
        when(feedback.rate(0, null)).thenThrow(
                new WorkflowUpdateException(FEEDBACK_EXECUTION, "update-1", "rate", validatorFailure));

        var result = service.rate(BOOKING_ID, 0, null).orElseThrow();

        assertThat(result.ok()).isFalse();
        assertThat(result.message()).isEqualTo("Stars must be between 1 and 5");
    }

    // A closed child refuses every Update before its validator runs: the result it returned says why.
    @Test
    void ratingARatedChildSaysItIsAlreadyRated() {
        givenClosedChildReturned(FeedbackState.RATED);

        var result = service.rate(BOOKING_ID, 5, null).orElseThrow();

        assertThat(result.ok()).isFalse();
        assertThat(result.message()).isEqualTo(FeedbackWorkflow.RIDE_ALREADY_RATED);
    }

    @Test
    void ratingAnExpiredChildSaysTheWindowIsClosed() {
        givenClosedChildReturned(FeedbackState.EXPIRED);

        var result = service.rate(BOOKING_ID, 5, null).orElseThrow();

        assertThat(result.ok()).isFalse();
        assertThat(result.message()).isEqualTo(FeedbackWorkflow.FEEDBACK_WINDOW_CLOSED);
    }

    @Test
    void ratingATerminatedChildSaysItClosedWithoutARating() {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        when(feedback.rate(5, null)).thenThrow(new WorkflowNotFoundException(FEEDBACK_EXECUTION, null, null));
        when(untypedFeedback.getResult(FeedbackState.class)).thenThrow(new WorkflowFailedException(
                FEEDBACK_EXECUTION,
                "FeedbackWorkflow",
                EventType.EVENT_TYPE_WORKFLOW_EXECUTION_TERMINATED,
                0,
                RetryState.RETRY_STATE_NON_RETRYABLE_FAILURE,
                null));

        var result = service.rate(BOOKING_ID, 5, null).orElseThrow();

        assertThat(result.ok()).isFalse();
        assertThat(result.message()).isEqualTo(FeedbackService.CLOSED_WITHOUT_RATING);
    }

    private void givenClosedChildReturned(FeedbackState finalState) {
        when(booking.view()).thenReturn(bookingView(FEEDBACK_ID));
        when(feedback.rate(5, null)).thenThrow(new WorkflowNotFoundException(FEEDBACK_EXECUTION, null, null));
        when(untypedFeedback.getResult(FeedbackState.class)).thenReturn(finalState);
    }

    private static BookingView bookingView(String feedbackWorkflowId) {
        return new BookingView(null, null, null, null, null, null, null, null, null, null, feedbackWorkflowId);
    }

    private static WorkflowExecutionDescription describe(WorkflowExecutionStatus status) {
        var info = WorkflowExecutionInfo.newBuilder().setStatus(status).build();
        var response = DescribeWorkflowExecutionResponse.newBuilder().setWorkflowExecutionInfo(info).build();
        return new WorkflowExecutionDescription(response, DefaultDataConverter.STANDARD_INSTANCE);
    }
}
