package io.temporal.demos.statemachine.frontend.booking.detail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import io.temporal.api.common.v1.ActivityType;
import io.temporal.api.common.v1.Memo;
import io.temporal.api.common.v1.Payload;
import io.temporal.api.common.v1.SearchAttributes;
import io.temporal.api.enums.v1.PendingActivityState;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.failure.v1.Failure;
import io.temporal.api.workflow.v1.PendingActivityInfo;
import io.temporal.api.workflow.v1.WorkflowExecutionInfo;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.demos.statemachine.api.AllowedTransition;
import io.temporal.demos.statemachine.api.BookingAction;
import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.BookingView;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.DemoOptions;
import org.junit.jupiter.api.Test;

class DetailServiceTest {
    private static final String WORKER_UNAVAILABLE = "Worker unavailable";
    private static final String UI_URL = "http://localhost:8233/namespaces/default/workflows/booking-abc123";

    @Test
    void fallsBackOnWhatTheServerRecordedWhenTheQueryFails() {
        var info = WorkflowExecutionInfo.newBuilder()
                .setStatus(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING)
                .setMemo(Memo.newBuilder()
                        .putFields(Bookings.MEMO_CUSTOMER_NAME, payload("Bob Durand"))
                        .putFields(Bookings.MEMO_PICKUP_TIME, payload("2026-12-09T10:15:30Z")))
                .setSearchAttributes(SearchAttributes.newBuilder()
                        .putIndexedFields(Bookings.BOOKING_STATUS.getName(), keyword("DRIVER_ASSIGNED")))
                .build();

        var detail = DetailService.toDetail(describe(info), null, WORKER_UNAVAILABLE, true, UI_URL);

        assertThat(detail.executionStatus()).isEqualTo("Running");
        assertThat(detail.recordedStatus()).isEqualTo(BookingStatus.DRIVER_ASSIGNED);
        assertThat(detail.customerName()).isEqualTo("Bob Durand");
        assertThat(detail.pickupTime()).isEqualTo(Instant.parse("2026-12-09T10:15:30Z"));
        assertThat(detail.view()).isNull();
        assertThat(detail.viewError()).isEqualTo(WORKER_UNAVAILABLE);
        assertThat(detail.workerUnavailable()).isTrue();
        assertThat(detail.driverDeadline()).isNull();
        assertThat(detail.stateDiagram()).isNull();
    }

    @Test
    void leavesRecordedFieldsEmptyWhenTheServerHasNone() {
        // Before its first workflow task, a booking has no BookingStatus search attribute yet.
        var info = WorkflowExecutionInfo.newBuilder()
                .setStatus(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING)
                .build();

        var detail = DetailService.toDetail(describe(info), null, WORKER_UNAVAILABLE, true, UI_URL);

        assertThat(detail.recordedStatus()).isNull();
        assertThat(detail.customerName()).isNull();
        assertThat(detail.pickupTime()).isNull();
        assertThat(detail.pendingActivities()).isEmpty();
    }

    @Test
    void combinesTheQueryAnswerWithTheServerDescription() {
        var request = new BookingRequest(
                "abc123",
                "Bob Durand",
                "Central Station",
                "Opera House",
                Instant.parse("2026-12-09T10:15:30Z"),
                Duration.ofMinutes(1),
                DemoOptions.defaults());
        var view = new BookingView(
                request,
                BookingStatus.REQUESTED,
                null,
                List.of(),
                List.of(),
                null,
                List.of(BookingAction.CANCEL),
                List.of(new AllowedTransition(BookingStatus.REQUESTED, BookingStatus.CONFIRMED, null)),
                null,
                List.of(),
                null);

        var detail = DetailService.toDetail(describe(running()), view, null, false, UI_URL);

        assertThat(detail.view()).isEqualTo(view);
        assertThat(detail.viewError()).isNull();
        assertThat(detail.workerUnavailable()).isFalse();
        assertThat(detail.driverDeadline()).isEqualTo(Instant.parse("2026-12-09T10:14:30Z"));
        assertThat(detail.stateDiagram()).isEqualTo(StateDiagram.of(view));
        assertThat(detail.temporalUiUrl()).isEqualTo(UI_URL);
    }

    // A payment retried by Temporal: describe() reports the attempt, why the last one failed and when the next starts.
    @Test
    void pendingActivityShowsItsRetries() {
        var nextAttemptTime = Instant.parse("2026-12-09T10:15:30.5Z");
        var activity = PendingActivityInfo.newBuilder()
                .setActivityType(ActivityType.newBuilder().setName("CapturePayment"))
                .setState(PendingActivityState.PENDING_ACTIVITY_STATE_SCHEDULED)
                .setAttempt(3)
                .setLastFailure(Failure.newBuilder().setMessage("Payment gateway timeout"))
                .setNextAttemptScheduleTime(Timestamp.newBuilder()
                        .setSeconds(nextAttemptTime.getEpochSecond())
                        .setNanos(nextAttemptTime.getNano()))
                .build();

        var detail = DetailService.toDetail(describe(running(), activity), null, WORKER_UNAVAILABLE, true, UI_URL);

        assertThat(detail.pendingActivities()).containsExactly(
                new PendingActivity("CapturePayment", "SCHEDULED", 3, "Payment gateway timeout", nextAttemptTime));
    }

    @Test
    void pendingActivityOnItsFirstAttemptHasNoFailureAndNoRetry() {
        var activity = PendingActivityInfo.newBuilder()
                .setActivityType(ActivityType.newBuilder().setName("ReserveSupplier"))
                .setState(PendingActivityState.PENDING_ACTIVITY_STATE_STARTED)
                .setAttempt(1)
                .build();

        var detail = DetailService.toDetail(describe(running(), activity), null, WORKER_UNAVAILABLE, true, UI_URL);

        assertThat(detail.pendingActivities())
                .containsExactly(new PendingActivity("ReserveSupplier", "STARTED", 1, null, null));
    }

    private static WorkflowExecutionInfo running() {
        return WorkflowExecutionInfo.newBuilder()
                .setStatus(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING)
                .build();
    }

    private static WorkflowExecutionDescription describe(
            WorkflowExecutionInfo info, PendingActivityInfo... activities) {
        var response = DescribeWorkflowExecutionResponse.newBuilder()
                .setWorkflowExecutionInfo(info)
                .addAllPendingActivities(List.of(activities))
                .build();
        return new WorkflowExecutionDescription(response, DefaultDataConverter.STANDARD_INSTANCE);
    }

    private static Payload payload(String value) {
        return DefaultDataConverter.STANDARD_INSTANCE.toPayload(value).orElseThrow();
    }

    /** The server tags each search attribute with its type; the SDK needs that tag to decode it. */
    private static Payload keyword(String value) {
        return payload(value).toBuilder()
                .putMetadata("type", ByteString.copyFromUtf8("Keyword"))
                .build();
    }
}
