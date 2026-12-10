package io.temporal.demos.statemachine.frontend.booking.action;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.temporal.client.WorkflowClient;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import org.junit.jupiter.api.Test;

class ActionServiceTest {
    @Test
    void driverEtaSignalsTheBookingWorkflow() {
        var client = mock(WorkflowClient.class);
        var workflow = mock(BookingWorkflow.class);
        when(client.newWorkflowStub(BookingWorkflow.class, "booking-8f3a2c")).thenReturn(workflow);

        new ActionService(client).driverEta("8f3a2c", 5);

        verify(workflow).driverEta(5);
    }
}
