package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import com.google.protobuf.ByteString;
import io.temporal.api.common.v1.Memo;
import io.temporal.api.common.v1.Payload;
import io.temporal.api.common.v1.SearchAttributes;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.workflow.v1.WorkflowExecutionInfo;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.Bookings;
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

    private static WorkflowExecutionDescription describe(WorkflowExecutionInfo info) {
        var response = DescribeWorkflowExecutionResponse.newBuilder().setWorkflowExecutionInfo(info).build();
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
