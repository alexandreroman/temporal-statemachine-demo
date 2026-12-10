package io.temporal.demos.statemachine.frontend.booking.list;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import io.temporal.demos.statemachine.api.BookingStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ListServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-09T10:15:30.123456Z");
    private static final Duration STUCK_AFTER = Duration.ofMinutes(2);

    @Test
    void allFilterOnlySelectsBookingWorkflows() {
        var query = ListService.visibilityQuery(ListFilter.ALL, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow'");
    }

    @Test
    void runningFilterAddsExecutionStatus() {
        var query = ListService.visibilityQuery(ListFilter.RUNNING, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND ExecutionStatus='Running'");
    }

    @Test
    void statusAddsBookingStatusSearchAttribute() {
        var query = ListService.visibilityQuery(ListFilter.ALL, BookingStatus.DRIVER_ASSIGNED, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND BookingStatus='DRIVER_ASSIGNED'");
    }

    @Test
    void stuckFilterSelectsConfirmedBookingsStartedBeforeTheThreshold() {
        var query = ListService.visibilityQuery(ListFilter.STUCK, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND BookingStatus='CONFIRMED'"
                + " AND StartTime < '2026-12-09T10:13:30Z'");
    }

    // Each completed booking starts a feedback child workflow, in the same namespace: only the workflow type keeps
    // these children (booking-<id>-feedback) out of the booking list.
    @ParameterizedTest
    @EnumSource(ListFilter.class)
    void everyFilterLeavesOutFeedbackWorkflows(ListFilter filter) {
        var query = ListService.visibilityQuery(filter, null, NOW, STUCK_AFTER);

        assertThat(query).startsWith("WorkflowType='BookingWorkflow'");
    }
}
