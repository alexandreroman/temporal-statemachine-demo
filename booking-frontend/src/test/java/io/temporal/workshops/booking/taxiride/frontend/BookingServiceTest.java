package io.temporal.workshops.booking.taxiride.frontend;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import org.junit.jupiter.api.Test;

class BookingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:15:30.123456Z");
    private static final Duration STUCK_AFTER = Duration.ofMinutes(2);
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();

    @Test
    void allFilterOnlySelectsBookingWorkflows() {
        var query = BookingService.visibilityQuery(ListFilter.ALL, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow'");
    }

    @Test
    void runningFilterAddsExecutionStatus() {
        var query = BookingService.visibilityQuery(ListFilter.RUNNING, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND ExecutionStatus='Running'");
    }

    @Test
    void statusAddsBookingStatusSearchAttribute() {
        var query = BookingService.visibilityQuery(ListFilter.ALL, BookingStatus.DRIVER_ASSIGNED, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND BookingStatus='DRIVER_ASSIGNED'");
    }

    @Test
    void stuckFilterSelectsConfirmedBookingsStartedBeforeTheThreshold() {
        var query = BookingService.visibilityQuery(ListFilter.STUCK, null, NOW, STUCK_AFTER);

        assertThat(query).isEqualTo("WorkflowType='BookingWorkflow' AND BookingStatus='CONFIRMED'"
                + " AND StartTime < '2026-12-09T10:13:30Z'");
    }

    @Test
    void rejectionMessageIsTheValidatorMessage() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot pick up: booking is CONFIRMED, expected DRIVER_ASSIGNED", "java.lang.IllegalStateException");
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", validatorFailure);

        assertThat(BookingService.rejectionMessage(exception))
                .isEqualTo("Cannot pick up: booking is CONFIRMED, expected DRIVER_ASSIGNED");
    }

    @Test
    void rejectionMessageLooksDownTheCauseChain() {
        var validatorFailure = ApplicationFailure.newFailure(
                "Cannot assign a driver: driver ID is required", "java.lang.IllegalArgumentException");
        var wrapper = new RuntimeException("wrapper", validatorFailure);
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "driverAssigned", wrapper);

        assertThat(BookingService.rejectionMessage(exception))
                .isEqualTo("Cannot assign a driver: driver ID is required");
    }

    @Test
    void rejectionMessageFallsBackToTheExceptionMessage() {
        var exception = new WorkflowUpdateException(EXECUTION, "update-1", "pickUp", null);

        assertThat(BookingService.rejectionMessage(exception)).isEqualTo(exception.getMessage());
    }
}
