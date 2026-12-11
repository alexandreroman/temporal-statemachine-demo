package io.temporal.demos.statemachine.frontend.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.ByteString;
import io.temporal.api.common.v1.Payload;
import io.temporal.api.common.v1.SearchAttributes;
import io.temporal.api.workflow.v1.WorkflowExecutionInfo;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.client.WorkflowExecutionDescription;
import io.temporal.common.converter.DefaultDataConverter;
import io.temporal.demos.statemachine.api.BookingStatus;
import io.temporal.demos.statemachine.api.Bookings;
import org.junit.jupiter.api.Test;

class RecordedFieldsTest {
    @Test
    void knownStatusIsDecoded() {
        assertThat(RecordedFields.bookingStatus(withBookingStatus("PICKED_UP"))).isEqualTo(BookingStatus.PICKED_UP);
    }

    // A worker newer than this frontend may record a status it does not know: the booking shows no status, and the
    // list it belongs to still loads.
    @Test
    void unknownStatusIsLeftEmpty() {
        assertThat(RecordedFields.bookingStatus(withBookingStatus("RETURNED_TO_BASE"))).isNull();
    }

    private static WorkflowExecutionDescription withBookingStatus(String status) {
        var info = WorkflowExecutionInfo.newBuilder()
                .setSearchAttributes(SearchAttributes.newBuilder()
                        .putIndexedFields(Bookings.BOOKING_STATUS.getName(), keyword(status)))
                .build();
        var response = DescribeWorkflowExecutionResponse.newBuilder().setWorkflowExecutionInfo(info).build();
        return new WorkflowExecutionDescription(response, DefaultDataConverter.STANDARD_INSTANCE);
    }

    /** The server tags each search attribute with its type; the SDK needs that tag to decode it. */
    private static Payload keyword(String value) {
        return DefaultDataConverter.STANDARD_INSTANCE.toPayload(value).orElseThrow().toBuilder()
                .putMetadata("type", ByteString.copyFromUtf8("Keyword"))
                .build();
    }
}
